package com.miclaw.api

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.io.DataOutputStream

class MainService : Service() {
    companion object {
        private const val TAG = "MiclawApiService"
        private const val CHANNEL_ID = "miclaw_api"
        private const val NOTIF_ID = 1
        var instance: MainService? = null
            private set
    }

    private var server: OpenAIServer? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Starting..."))
        Log.i(TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val port = (application as App).getPort()

        if (server != null) {
            Log.i(TAG, "Server already running")
            return START_STICKY
        }

        // Try to grant permission via root
        grantPermissionViaRoot()

        // Bind to Miclaw
        val bound = MiclawClient.bind(this)
        val status = if (MiclawClient.isConnected()) {
            "Miclaw connected"
        } else {
            "Miclaw not connected - install Shizuku or grant permission"
        }

        // Start HTTP server regardless (will return errors if not connected)
        try {
            server = OpenAIServer(port).apply { start() }
            updateNotification("Listening on :$port ($status)")
            Log.i(TAG, "OpenAI API server started on port $port, $status")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start HTTP server", e)
            updateNotification("Failed to start: ${e.message}")
        }

        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        MiclawClient.unbind()
        instance = null
        super.onDestroy()
        Log.i(TAG, "Service destroyed")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Try to grant Miclaw's permission using root (KSU).
     * This may work for non-signature permissions.
     */
    private fun grantPermissionViaRoot() {
        try {
            val process = Runtime.getRuntime().exec("su")
            val os = DataOutputStream(process.outputStream)
            os.writeBytes("pm grant com.miclaw.api com.aios.osbot.permission.EXTERNAL_AGENT\n")
            os.writeBytes("exit\n")
            os.flush()
            val exitCode = process.waitFor()
            if (exitCode == 0) {
                Log.i(TAG, "Permission granted via root")
            } else {
                Log.w(TAG, "Root permission grant failed (exit=$exitCode), trying without")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Root not available for permission grant: ${e.message}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "MiclawAPI Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Miclaw OpenAI API bridge" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("MiclawAPI")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }
}
