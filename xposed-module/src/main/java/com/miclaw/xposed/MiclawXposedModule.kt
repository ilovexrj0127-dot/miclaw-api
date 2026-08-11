package com.miclaw.xposed

import android.content.Context
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

/**
 * MiclawAPI Xposed Module
 * 
 * Hooks into Xiaomi Miclaw app to:
 * 1. Extract serviceToken from account database
 * 2. Start HTTP server on localhost:9120
 * 3. Provide OpenAI-compatible API endpoint
 */
class MiclawXposedModule : IXposedHookLoadPackage {
    
    companion object {
        private const val TAG = "MiclawXposed"
        private const val MICLAW_PACKAGE = "com.xiaomi.miclaw"
        private const val API_PORT = 9120
        private const val MICLAW_API = "https://api.miclaw.xiaomi.net/osbot/pc/llm/v1/chat/completions"
    }
    
    private var serviceToken: String = ""
    private var cUserId: String = ""
    private var context: Context? = null
    
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != MICLAW_PACKAGE) return
        
        Log.i(TAG, "Hooking into Miclaw app: ${lpparam.packageName}")
        
        // Hook Application.onCreate to get context and start server
        XposedHelpers.findAndHookMethod(
            "android.app.Application",
            lpparam.classLoader,
            "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val app = param.thisObject as Context
                    context = app
                    
                    // Try to load token from system account
                    if (loadTokenFromSystem()) {
                        Log.i(TAG, "Loaded token from system account")
                    } else {
                        Log.w(TAG, "Failed to load token from system, will use manual set")
                    }
                    
                    // Start HTTP server
                    startHttpServer()
                }
            }
        )
    }
    
    private fun loadTokenFromSystem(): Boolean {
        return try {
            val dbFile = File("/data/system_ce/0/accounts_ce.db")
            if (!dbFile.isFile) {
                Log.e(TAG, "System account DB not found")
                return false
            }
            
            val db = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            
            db.use {
                it.rawQuery(
                    """SELECT a.name, a.password, t.authtoken,
                       COALESCE((SELECT value FROM extras WHERE accounts_id=a._id AND key='encrypted_user_id'), '')
                FROM accounts a
                JOIN authtokens t ON t.accounts_id=a._id
                WHERE a.type='com.xiaomi' AND t.type='osbotapi'
                LIMIT 1""",
                    emptyArray()
                ).use { cursor ->
                    if (!cursor.moveToFirst()) return false
                    
                    val token = cursor.getString(2).orEmpty().substringBeforeLast(',')
                    val cId = cursor.getString(3).orEmpty()
                    
                    if (token.isNotBlank()) {
                        serviceToken = token
                        cUserId = cId
                        true
                    } else {
                        false
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read system account", e)
            false
        }
    }
    
    private fun startHttpServer() {
        Thread {
            try {
                val serverSocket = ServerSocket(API_PORT)
                Log.i(TAG, "HTTP Server started on port $API_PORT")
                
                while (true) {
                    val client = serverSocket.accept()
                    Thread {
                        handleRequest(client)
                    }.start()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Server error", e)
            }
        }.start()
    }
    
    private fun handleRequest(client: java.net.Socket) {
        try {
            val input = client.getInputStream().bufferedReader()
            val output = client.getOutputStream()
            
            // Read request
            val requestLine = input.readLine()
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine()
                if (line.isNullOrEmpty()) break
                val parts = line.split(": ", limit = 2)
                if (parts.size == 2) {
                    headers[parts[0].lowercase()] = parts[1]
                }
            }
            
            // Read body if present
            val body = if (headers.containsKey("content-length")) {
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                val buffer = CharArray(length)
                input.read(buffer, 0, length)
                String(buffer)
            } else ""
            
            // Parse request
            val method = requestLine?.split(" ")?.getOrNull(0)
            val path = requestLine?.split(" ")?.getOrNull(1)
            
            Log.i(TAG, "Request: $method $path")
            
            // Handle requests
            val response = when {
                path == "/v1/models" && method == "GET" -> handleModels()
                path == "/v1/chat/completions" && method == "POST" -> handleChatCompletion(body)
                path == "/api/v1/token" && method == "GET" -> handleGetToken()
                path == "/api/v1/token" && method == "POST" -> handleSetToken(body)
                else -> JSONObject().apply {
                    put("error", "Not found")
                }.toString()
            }
            
            // Send response
            val responseBytes = response.toByteArray()
            val httpResponse = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${responseBytes.size}\r\n" +
                "Connection: close\r\n" +
                "\r\n"
            
            output.write(httpResponse.toByteArray())
            output.write(responseBytes)
            output.flush()
            
            client.close()
            
        } catch (e: Exception) {
            Log.e(TAG, "Request handling error", e)
            client.close()
        }
    }
    
    private fun handleModels(): String {
        return JSONObject().apply {
            put("object", "list")
            put("data", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", "miclaw")
                    put("object", "model")
                    put("owned_by", "xiaomi")
                })
                put(JSONObject().apply {
                    put("id", "xiaomi/mimo")
                    put("object", "model")
                    put("owned_by", "xiaomi")
                })
            })
        }.toString()
    }
    
    private fun handleChatCompletion(body: String): String {
        return try {
            val request = JSONObject(body)
            val messages = request.optJSONArray("messages") ?: JSONArray()
            val stream = request.optBoolean("false")
            
            // Get user message
            val userMessage = messages.optJSONObject(0)
                ?.optString("content", "") ?: ""
            
            if (serviceToken.isBlank()) {
                return JSONObject().apply {
                    put("error", JSONObject().apply {
                        put("message", "Token not set. Use /api/v1/token to set it.")
                        put("type", "authentication_error")
                    })
                }.toString()
            }
            
            // Call Miclaw API
            val result = callMiclawApi(userMessage)
            
            if (result.isSuccess) {
                JSONObject().apply {
                    put("id", "chatcmpl-${System.currentTimeMillis()}")
                    put("object", "chat.completion")
                    put("created", System.currentTimeMillis() / 1000)
                    put("model", request.optString("model", "miclaw"))
                    put("choices", JSONArray().apply {
                        put(JSONObject().apply {
                            put("index", 0)
                            put("message", JSONObject().apply {
                                put("role", "assistant")
                                put("content", result.getOrNull())
                            })
                            put("finish_reason", "stop")
                        })
                    })
                    put("usage", JSONObject().apply {
                        put("prompt_tokens", 0)
                        put("completion_tokens", 0)
                        put("total_tokens", 0)
                    })
                }.toString()
            } else {
                JSONObject().apply {
                    put("error", JSONObject().apply {
                        put("message", result.exceptionOrNull()?.message ?: "Unknown error")
                        put("type", "server_error")
                    })
                }.toString()
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("error", JSONObject().apply {
                    put("message", e.message)
                    put("type", "server_error")
                })
            }.toString()
        }
    }
    
    private fun handleGetToken(): String {
        return JSONObject().apply {
            put("token_set", serviceToken.isNotBlank())
            put("token_preview", if (serviceToken.isNotBlank()) {
                serviceToken.take(10) + "..."
            } else {
                ""
            })
        }.toString()
    }
    
    private fun handleSetToken(body: String): String {
        return try {
            val request = JSONObject(body)
            val token = request.optString("token", "")
            val cId = request.optString("cUserId", "")
            
            if (token.isNotBlank()) {
                serviceToken = token
                cUserId = cId
                JSONObject().apply {
                    put("success", true)
                    put("message", "Token updated successfully")
                }.toString()
            } else {
                JSONObject().apply {
                    put("success", false)
                    put("message", "Token is empty")
                }.toString()
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("success", false)
                put("message", e.message)
            }.toString()
        }
    }
    
    private fun callMiclawApi(prompt: String): Result<String> {
        return try {
            val cookie = buildString {
                append("serviceToken=").append(serviceToken)
                if (cUserId.isNotBlank()) append("; cUserId=").append(cUserId)
            }
            
            val body = JSONObject().apply {
                put("model", "xiaomi/mimo")
                put("messages", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }))
                put("temperature", 0.1)
                put("max_tokens", 1024)
                put("stream", false)
            }
            
            val conn = URL(MICLAW_API).openConnection() as HttpURLConnection
            conn.apply {
                requestMethod = "POST"
                connectTimeout = 90_000
                readTimeout = 90_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "node")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Cookie", cookie)
            }
            
            val bodyBytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { it.write(bodyBytes) }
            
            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().readText()
            } else {
                val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                conn.disconnect()
                return Result.failure(IllegalStateException("Miclaw HTTP $code: ${err.take(300)}"))
            }
            conn.disconnect()
            
            val response = JSONObject(text)
            val content = response.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                ?: ""
            
            if (content.isBlank()) {
                Result.failure(IllegalStateException("Empty response from Miclaw"))
            } else {
                Result.success(content)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Miclaw API call failed", e)
            Result.failure(e)
        }
    }
}
