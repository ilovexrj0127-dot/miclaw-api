package com.miclaw.api

import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * OpenAI-compatible HTTP API server.
 * POST /v1/chat/completions → forwards to Miclaw via AIDL.
 * GET  /v1/models            → returns a stub model list.
 * GET  /health               → health check.
 */
class OpenAIServer(port: Int) : NanoHTTPD("127.0.0.1", port) {
    companion object {
        private const val TAG = "OpenAIServer"
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method

        return when {
            method == Method.GET && uri == "/health" ->
                newFixedLengthResponse(Response.Status.OK, "application/json",
                    JSONObject().put("status", "ok").put("miclaw", MiclawClient.isConnected()).toString())

            method == Method.GET && uri == "/v1/models" ->
                newFixedLengthResponse(Response.Status.OK, "application/json", modelsResponse())

            method == Method.POST && uri == "/v1/chat/completions" ->
                handleChatCompletion(session)

            else ->
                newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json",
                    errorJson("not_found", "Endpoint not found: $method $uri"))
        }
    }

    private fun handleChatCompletion(session: IHTTPSession): Response {
        // Read body
        val bodyMap = HashMap<String, String>()
        try {
            session.parseBody(bodyMap)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse body", e)
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json",
                errorJson("bad_request", "Failed to parse request body"))
        }

        val body = bodyMap["postData"] ?: ""
        if (body.isBlank()) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json",
                errorJson("bad_request", "Empty request body"))
        }

        return try {
            val request = JSONObject(body)
            val messages = request.optJSONArray("messages") ?: JSONArray()
            val stream = request.optBoolean("stream", false)

            // Extract text prompt and optional image from messages
            val prompt = StringBuilder()
            var imageBase64: String? = null
            var imageMimeType: String? = null

            for (i in 0 until messages.length()) {
                val msg = messages.getJSONObject(i)
                val role = msg.optString("role", "user")
                val content = msg.opt("content")

                when (content) {
                    is String -> {
                        if (prompt.isNotEmpty()) prompt.append("\n")
                        prompt.append(content)
                    }
                    is JSONArray -> {
                        for (j in 0 until content.length()) {
                            val part = content.getJSONObject(j)
                            when (part.optString("type")) {
                                "text" -> {
                                    if (prompt.isNotEmpty()) prompt.append("\n")
                                    prompt.append(part.optString("text"))
                                }
                                "image_url" -> {
                                    val url = part.optJSONObject("image_url")?.optString("url") ?: ""
                                    if (url.startsWith("data:")) {
                                        // data:image/jpeg;base64,...
                                        val comma = url.indexOf(',')
                                        if (comma > 0) {
                                            val meta = url.substring(0, comma)
                                            imageMimeType = meta.substringAfter(":").substringBefore(";")
                                            imageBase64 = url.substring(comma + 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (prompt.isBlank() && imageBase64 == null) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json",
                    errorJson("bad_request", "No content in messages"))
            }

            // Call Miclaw
            val result = MiclawClient.analyze(
                prompt = prompt.toString().ifBlank { "Describe this image" },
                imageBase64 = imageBase64,
                imageMimeType = imageMimeType
            )

            result.fold(
                onSuccess = { text ->
                    val model = request.optString("model", "miclaw")
                    if (stream) {
                        // Return as SSE stream (single chunk)
                        newChunkedResponse(Response.Status.OK, "text/event-stream", streamResponse(model, text))
                    } else {
                        newFixedLengthResponse(Response.Status.OK, "application/json",
                            chatResponse(model, text))
                    }
                },
                onFailure = { error ->
                    Log.e(TAG, "Miclaw analysis failed", error)
                    val status = when {
                        error.message?.contains("not connected") == true -> Response.Status.SERVICE_UNAVAILABLE
                        error.message?.contains("timeout") == true -> Response.Status.GATEWAY_TIMEOUT
                        else -> Response.Status.INTERNAL_ERROR
                    }
                    newFixedLengthResponse(status, "application/json",
                        errorJson("miclaw_error", error.message ?: "Unknown error"))
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Request processing failed", e)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json",
                errorJson("internal_error", e.message ?: "Internal error"))
        }
    }

    private fun chatResponse(model: String, text: String): String = JSONObject().apply {
        put("id", "chatcmpl-${UUID.randomUUID()}")
        put("object", "chat.completion")
        put("created", System.currentTimeMillis() / 1000)
        put("model", model)
        put("choices", JSONArray().put(JSONObject().apply {
            put("index", 0)
            put("message", JSONObject().apply {
                put("role", "assistant")
                put("content", text)
            })
            put("finish_reason", "stop")
        }))
        put("usage", JSONObject().apply {
            put("prompt_tokens", 0)
            put("completion_tokens", 0)
            put("total_tokens", 0)
        })
    }.toString()

    private fun streamResponse(model: String, text: String): NanoHTTPD.Response {
        val chunk = JSONObject().apply {
            put("id", "chatcmpl-${UUID.randomUUID()}")
            put("object", "chat.completion.chunk")
            put("created", System.currentTimeMillis() / 1000)
            put("model", model)
            put("choices", JSONArray().put(JSONObject().apply {
                put("index", 0)
                put("delta", JSONObject().apply {
                    put("role", "assistant")
                    put("content", text)
                })
                put("finish_reason", "stop")
            }))
        }.toString()

        val stream = "data: $chunk\n\ndata: [DONE]\n\n".byteInputStream()
        return newChunkedResponse(Response.Status.OK, "text/event-stream", stream)
    }

    private fun modelsResponse(): String = JSONObject().apply {
        put("object", "list")
        put("data", JSONArray().put(JSONObject().apply {
            put("id", "miclaw")
            put("object", "model")
            put("created", 1700000000)
            put("owned_by", "xiaomi")
        }))
    }.toString()

    private fun errorJson(code: String, message: String): String = JSONObject().apply {
        put("error", JSONObject().apply {
            put("message", message)
            put("type", code)
            put("code", code)
        })
    }.toString()
}
