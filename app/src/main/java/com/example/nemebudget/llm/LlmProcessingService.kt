package com.example.nemebudget.llm   // match your actual package

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.nemebudget.NemeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class LlmProcessingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 1. Build the silent notification and call startForeground FIRST,
        //    before any real work (you have ~5s from startForegroundService)

        scope.launch {
            try {
                val repo = (applicationContext as NemeApp).repository   // CHANGE 1: same access path your listener uses
                repo.processPendingNotifications(limit = 10)            // CHANGE 2: the repository, not the pipeline
            } finally {
                stopSelf(startId)                                       // startId version, per above
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "processing"
        const val NOTIFICATION_ID = 1
        const val EXTRA_LIMIT = "limit"      // renamed: you no longer pass notification text

        fun start(context: Context, limit: Int = 10) {
            val intent = Intent(context, LlmProcessingService::class.java)
                .putExtra(EXTRA_LIMIT, limit)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}