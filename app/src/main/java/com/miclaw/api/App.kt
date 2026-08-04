package com.miclaw.api

import android.app.Application
import android.util.Log

class App : Application() {
    companion object {
        private const val TAG = "MiclawApiApp"
        const val PREFS = "miclaw_api"
        const val KEY_PORT = "port"
        const val DEFAULT_PORT = 9120
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "MiclawAPI application started")
    }

    fun getPort(): Int =
        getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_PORT, DEFAULT_PORT)
}
