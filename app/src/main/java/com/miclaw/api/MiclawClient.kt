package com.miclaw.api

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Calls Xiaomi's Miclaw API directly via HTTP.
 * No AIDL binding needed — uses serviceToken from Xiaomi account.
 */
object MiclawClient {
    private const val TAG = "MiclawClient"
    private const val MICLAW_API = "https://api.miclaw.xiaomi.net/osbot/pc/llm/v1/chat/completions"
    private const val TIMEOUT_MS = 90_000

    private var serviceToken: String = ""
    private var cUserId: String = ""

    fun isConfigured(): Boolean = serviceToken.isNotBlank()

    /**
     * Read serviceToken from system Xiaomi account database (requires root).
     */
    fun loadFromSystemAccount(): Boolean {
        val dbFile = File("/data/system_ce/0/accounts_ce.db")
        if (!dbFile.isFile) {
            Log.e(TAG, "System account DB not found")
            return false
        }
        return try {
            val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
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
                        Log.i(TAG, "Loaded serviceToken from system account")
                        true
                    } else false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read system account", e)
            false
        }
    }

    fun setToken(token: String, cId: String = "") {
        serviceToken = token
        cUserId = cId
    }

    fun analyze(prompt: String, imageBase64: String?, imageMimeType: String?): Result<String> {
        if (serviceToken.isBlank()) {
            return Result.failure(IllegalStateException("serviceToken not set"))
        }

        val content = JSONArray()
        content.put(JSONObject().apply {
            put("type", "text")
            put("text", prompt)
        })
        if (imageBase64 != null) {
            content.put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().apply {
                    put("url", "data:${imageMimeType ?: "image/jpeg"};base64,$imageBase64")
                })
            })
        }

        val body = JSONObject().apply {
            put("model", "xiaomi/mimo")
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", content)
            }))
            put("temperature", 0.1)
            put("max_tokens", 1024)
            put("stream", false)
        }

        return try {
            val cookie = buildString {
                append("serviceToken=").append(serviceToken)
                if (cUserId.isNotBlank()) append("; cUserId=").append(cUserId)
            }

            val conn = URL(MICLAW_API).openConnection() as HttpURLConnection
            conn.apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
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

            // Parse OpenAI-style response
            val response = JSONObject(text)
            val choices = response.optJSONArray("choices")
            val content0 = choices?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                ?: ""

            if (content0.isBlank()) {
                Result.failure(IllegalStateException("Empty response from Miclaw"))
            } else {
                Result.success(content0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Miclaw API call failed", e)
            Result.failure(e)
        }
    }
}
