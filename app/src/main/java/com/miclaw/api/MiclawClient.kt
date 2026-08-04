package com.miclaw.api

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.util.Log
import com.aios.apptoolsdk.aidl.Attachment
import com.aios.apptoolsdk.aidl.IExternalAgentCallback
import com.aios.apptoolsdk.aidl.IExternalAgentService
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Binds to Miclaw's ExternalAgentService via AIDL.
 * Mirrors the binding logic from jizizr/signaldock.
 */
object MiclawClient {
    private const val TAG = "MiclawClient"
    private const val MICLAW_PACKAGE = "com.aios.osbot"
    private const val MICLAW_SERVICE = "com.aios.osbot.external.ExternalAgentService"
    private const val MICLAW_ACTION = "com.aios.osbot.action.EXTERNAL_AGENT"
    private const val MICLAW_PERMISSION = "com.aios.osbot.permission.EXTERNAL_AGENT"
    private const val MICLAW_AGENT_ID = "osbot.main"
    private const val CONNECT_TIMEOUT_S = 8L
    private const val ANALYSIS_TIMEOUT_S = 90L
    private const val MAX_UPLOAD_SIDE = 1600

    private var boundService: IExternalAgentService? = null
    private var boundContext: Context? = null
    private var connection: ServiceConnection? = null

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo(MICLAW_PACKAGE, 0)
        true
    } catch (_: Exception) { false }

    fun isPermissionGranted(context: Context): Boolean =
        context.checkSelfPermission(MICLAW_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /**
     * Binds to Miclaw's service. Call this once at startup.
     * Returns true if binding succeeded.
     */
    fun bind(context: Context): Boolean {
        if (boundService != null) return true
        if (!isInstalled(context)) {
            Log.e(TAG, "Miclaw not installed")
            return false
        }
        if (!isPermissionGranted(context)) {
            Log.e(TAG, "Miclaw permission not granted")
            return false
        }

        val intent = Intent(MICLAW_ACTION).apply {
            setClassName(MICLAW_PACKAGE, MICLAW_SERVICE)
        }

        val ready = CountDownLatch(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                boundService = IExternalAgentService.Stub.asInterface(binder)
                Log.i(TAG, "Miclaw service connected: $name")
                ready.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                Log.w(TAG, "Miclaw service disconnected: $name")
                boundService = null
            }
            override fun onNullBinding(name: ComponentName?) {
                Log.e(TAG, "Miclaw returned null binder")
                ready.countDown()
            }
        }

        return try {
            context.applicationContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            connection = conn
            boundContext = context
            ready.await(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            boundService != null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to bind Miclaw", e)
            false
        }
    }

    fun unbind() {
        val ctx = boundContext ?: return
        val conn = connection ?: return
        try {
            ctx.applicationContext.unbindService(conn)
        } catch (_: Exception) {}
        boundService = null
        connection = null
        boundContext = null
    }

    fun isConnected(): Boolean = boundService != null

    /**
     * Sends a prompt (with optional base64 image) to Miclaw and returns the response text.
     */
    fun analyze(prompt: String, imageBase64: String?, imageMimeType: String?): Result<String> {
        val service = boundService
            ?: return Result.failure(IllegalStateException("Miclaw service not connected"))

        // 1. Open session
        val appMeta = JSONObject().apply {
            put("package", "com.miclaw.api")
            put("name", "MiclawAPI")
        }.toString()

        val sessionId = try {
            service.openSession(appMeta, false)
        } catch (e: Exception) {
            return Result.failure(IllegalStateException("Failed to open Miclaw session", e))
        }

        if (sessionId.isNullOrBlank() || sessionId.startsWith("error:")) {
            return Result.failure(IllegalStateException("Miclaw session rejected: $sessionId"))
        }

        // 2. Prepare image attachment if present
        var imageFile: File? = null
        var imageFd: ParcelFileDescriptor? = null
        val attachments = mutableListOf<Attachment>()

        if (imageBase64 != null) {
            try {
                val ext = when (imageMimeType) {
                    "image/png" -> ".png"
                    "image/webp" -> ".webp"
                    else -> ".jpg"
                }
                imageFile = File.createTempFile("miclaw-img-", ext)
                val bytes = Base64.decode(imageBase64, Base64.DEFAULT)
                FileOutputStream(imageFile!!).use { it.write(bytes) }
                imageFd = ParcelFileDescriptor.open(imageFile, ParcelFileDescriptor.MODE_READ_ONLY)
                attachments.add(Attachment.fromFd("image$ext", imageMimeType ?: "image/jpeg", imageFd))
            } catch (e: Exception) {
                imageFile?.delete()
                runCatching { service.closeSession(sessionId) }
                return Result.failure(e)
            }
        }

        // 3. Submit and wait
        val completed = CountDownLatch(1)
        val response = AtomicReference<String?>()
        val failure = AtomicReference<Throwable?>()

        val callback = object : IExternalAgentCallback.Stub() {
            override fun onTextDelta(sessionId: String?, delta: String?) {}
            override fun onComplete(sid: String?, resultJson: String?, atts: MutableList<Attachment>?) {
                try {
                    response.set(extractText(resultJson))
                } catch (e: Exception) {
                    failure.set(e)
                } finally {
                    atts.orEmpty().forEach { runCatching { it.fd?.close() } }
                    completed.countDown()
                }
            }
            override fun onError(sid: String?, errorJson: String?) {
                failure.set(IllegalStateException(parseError(errorJson)))
                completed.countDown()
            }
            override fun onReasoningDelta(sid: String?, delta: String?) {}
            override fun onToolEvent(sid: String?, eventJson: String?) {}
            override fun onTtsEvent(sid: String?, eventJson: String?) {}
        }

        return try {
            val request = JSONObject().apply {
                put("type", "message")
                put("text", prompt)
            }.toString()

            service.submit(sessionId, request, attachments, callback)
            imageFd?.close()
            imageFile?.delete()

            if (!completed.await(ANALYSIS_TIMEOUT_S, TimeUnit.SECONDS)) {
                Result.failure(IllegalStateException("Miclaw response timeout"))
            } else {
                failure.get()?.let { Result.failure(it) }
                    ?: response.get()?.takeIf { it.isNotBlank() }?.let { Result.success(it) }
                    ?: Result.failure(IllegalStateException("Miclaw returned empty result"))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Miclaw call failed", e))
        } finally {
            runCatching { imageFd?.close() }
            imageFile?.delete()
            runCatching { service.closeSession(sessionId) }
        }
    }

    private fun extractText(resultJson: String?): String {
        if (resultJson.isNullOrBlank()) return ""
        return try {
            val json = JSONObject(resultJson)
            json.optString("text", "").ifBlank {
                json.optString("content", "").ifBlank {
                    json.optString("result", resultJson)
                }
            }
        } catch (_: Exception) {
            resultJson ?: ""
        }
    }

    private fun parseError(errorJson: String?): String {
        if (errorJson.isNullOrBlank()) return "Unknown Miclaw error"
        return try {
            JSONObject(errorJson).optString("message", errorJson)
        } catch (_: Exception) { errorJson }
    }
}
