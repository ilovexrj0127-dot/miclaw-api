package com.miclaw.api

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log

class MainService : Service() {
    companion object {
        private const val TAG = "MiclawApiService"
        private const val CHANNEL_ID = "miclaw_api"
        private const val NOTIF_ID = 1
    }

    private var server: OpenAIServer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Starting..."))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val port = (application as App).getPort()

        if (server != null) return START_STICKY

        // Load serviceToken from system account (needs root)
        val loaded = MiclawClient.loadFromSystemAccount()
        val status = if (loaded) "Token loaded" else "No token - set via /token API"

        // Start HTTP server
        try {
            server = OpenAIServer(port).apply { start() }
            updateNotification("Listening on :$port ($status)")
            Log.i(TAG, "Server started on port $port, $status")
        } catch (e: Exception) {
            Log.e(TAG, "Server start failed", e)
            updateNotification("Failed: ${e.message}")
        }

        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "MiclawAPI", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("MiclawAPI").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setOngoing(true).build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }
}
