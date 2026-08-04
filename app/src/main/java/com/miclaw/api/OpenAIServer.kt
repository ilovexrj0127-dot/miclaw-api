package com.miclaw.api

import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class OpenAIServer(port: Int) : NanoHTTPD("127.0.0.1", port) {
    companion object {
        private const val TAG = "OpenAIServer"
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method

        return when {
            method == Method.GET && uri == "/health" ->
                jsonOk(JSONObject().put("status", "ok").put("token", MiclawClient.isConfigured()))

            method == Method.GET && uri == "/v1/models" ->
                jsonOk(JSONObject().apply {
                    put("object", "list")
                    put("data", JSONArray().put(JSONObject().apply {
                        put("id", "xiaomi/mimo"); put("object", "model"); put("owned_by", "xiaomi")
                    }))
                })

            method == Method.POST && uri == "/v1/chat/completions" ->
                handleChat(session)

            method == Method.POST && uri == "/token" ->
                handleSetToken(session)

            else -> jsonErr(Response.Status.NOT_FOUND, "Not found: $method $uri")
        }
    }

    private fun handleSetToken(session: IHTTPSession): Response {
        val body = readBody(session)
        val token = body.optString("serviceToken", "").trim()
        val cId = body.optString("cUserId", "").trim()
        if (token.isBlank()) return jsonErr(Response.Status.BAD_REQUEST, "serviceToken required")
        MiclawClient.setToken(token, cId)
        return jsonOk(JSONObject().put("ok", true))
    }

    private fun handleChat(session: IHTTPSession): Response {
        if (!MiclawClient.isConfigured()) {
            return jsonErr(Response.Status.SERVICE_UNAVAILABLE, "serviceToken not set. POST /token first.")
        }

        val body = readBody(session)
        val messages = body.optJSONArray("messages") ?: return jsonErr(Response.Status.BAD_REQUEST, "No messages")
        val stream = body.optBoolean("stream", false)

        val prompt = StringBuilder()
        var imgB64: String? = null
        var imgMime: String? = null

        for (i in 0 until messages.length()) {
            val msg = messages.getJSONObject(i)
            val content = msg.opt("content")
            when (content) {
                is String -> { if (prompt.isNotEmpty()) prompt.append("\n"); prompt.append(content) }
                is JSONArray -> {
                    for (j in 0 until content.length()) {
                        val part = content.getJSONObject(j)
                        when (part.optString("type")) {
                            "text" -> { if (prompt.isNotEmpty()) prompt.append("\n"); prompt.append(part.optString("text")) }
                            "image_url" -> {
                                val url = part.optJSONObject("image_url")?.optString("url") ?: ""
                                if (url.startsWith("data:")) {
                                    val comma = url.indexOf(',')
                                    if (comma > 0) {
                                        imgMime = url.substring(0, comma).substringAfter(":").substringBefore(";")
                                        imgB64 = url.substring(comma + 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (prompt.isBlank() && imgB64 == null) {
            return jsonErr(Response.Status.BAD_REQUEST, "Empty content")
        }

        val result = MiclawClient.analyze(prompt.toString().ifBlank { "Describe this image" }, imgB64, imgMime)
        return result.fold(
            onSuccess = { text ->
                val model = body.optString("model", "xiaomi/mimo")
                if (stream) {
                    val chunk = chatChunk(model, text)
                    val stream = "data: $chunk\n\ndata: [DONE]\n\n".byteInputStream()
                    newChunkedResponse(Response.Status.OK, "text/event-stream", stream)
                } else {
                    jsonOk(chatResponse(model, text))
                }
            },
            onFailure = { e ->
                Log.e(TAG, "Miclaw failed", e)
                val s = when {
                    e.message?.contains("HTTP 401") == true -> Response.Status.UNAUTHORIZED
                    e.message?.contains("timeout") == true -> Response.Status.GATEWAY_TIMEOUT
                    else -> Response.Status.INTERNAL_ERROR
                }
                jsonErr(s, e.message ?: "Unknown error")
            }
        )
    }

    private fun readBody(session: IHTTPSession): JSONObject {
        val map = HashMap<String, String>()
        session.parseBody(map)
        val raw = map["postData"] ?: ""
        return if (raw.isBlank()) JSONObject() else JSONObject(raw)
    }

    private fun chatResponse(model: String, text: String) = JSONObject().apply {
        put("id", "chatcmpl-${UUID.randomUUID()}")
        put("object", "chat.completion")
        put("created", System.currentTimeMillis() / 1000)
        put("model", model)
        put("choices", JSONArray().put(JSONObject().apply {
            put("index", 0)
            put("message", JSONObject().apply { put("role", "assistant"); put("content", text) })
            put("finish_reason", "stop")
        }))
        put("usage", JSONObject().apply {
            put("prompt_tokens", 0); put("completion_tokens", 0); put("total_tokens", 0)
        })
    }

    private fun chatChunk(model: String, text: String) = JSONObject().apply {
        put("id", "chatcmpl-${UUID.randomUUID()}")
        put("object", "chat.completion.chunk")
        put("created", System.currentTimeMillis() / 1000)
        put("model", model)
        put("choices", JSONArray().put(JSONObject().apply {
            put("index", 0)
            put("delta", JSONObject().apply { put("role", "assistant"); put("content", text) })
            put("finish_reason", "stop")
        }))
    }.toString()

    private fun jsonOk(data: JSONObject) =
        newFixedLengthResponse(Response.Status.OK, "application/json", data.toString())

    private fun jsonErr(status: Response.Status, msg: String) =
        newFixedLengthResponse(status, "application/json",
            JSONObject().apply { put("error", JSONObject().apply { put("message", msg) }) }.toString())
}
