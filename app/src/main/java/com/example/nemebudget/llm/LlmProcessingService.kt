package com.example.nemebudget.llm   // match your actual package

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.nemebudget.NemeApp
import com.example.nemebudget.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.jvm.java

class LlmProcessingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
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

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Processing", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Processing Transactions")
            .setSmallIcon(android.R.drawable.stat_notify_sync)  // their own icon
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }
}