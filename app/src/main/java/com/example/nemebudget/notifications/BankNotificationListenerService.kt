package com.example.nemebudget.notifications

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.nemebudget.db.AppDatabase
import com.example.nemebudget.db.RawNotification
import com.example.nemebudget.pipeline.TransactionalNotificationGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import android.content.SharedPreferences
import org.json.JSONObject
import android.os.Build
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.nemebudget.MainActivity
import com.example.nemebudget.NemeApp
import com.example.nemebudget.llm.LlmProcessingService
import com.example.nemebudget.repository.AppRepository
import kotlinx.coroutines.cancel
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * 1. The Interceptor
 * This Service runs constantly in the background (if the user grants permission).
 * Every single time ANY app on the phone posts a notification, Android calls `onNotificationPosted`.
 */
class BankNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo: AppRepository by lazy { (applicationContext as NemeApp).repository }
    // Written when settings change, read on every notification
    @Volatile private var ignoredApps: Set<String> = emptySet()

    private lateinit var prefs: SharedPreferences

    // Deduplication: tracks (packageName, text) -> lastSeenTimestamp
    private val seenNotifications = ConcurrentHashMap<String, Long>()
    private companion object {
        const val CAPTURE_CHANNEL_ID = "capture_confirmations"
        const val CAPTURE_NOTIFICATION_ID = 4201
        const val TEST_CHANNEL_ID = "test_bank_channel"   // same string as in SettingsScreen
        const val DUPLICATE_WINDOW_MS = 2 * 60 * 1000L
    }


    // Must be kept in a field: SharedPreferences only holds listeners weakly,
    // so a listener created inline would get garbage collected and silently stop working.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "app_settings_json") loadSettings()
    }
    private fun startProcessingService() {
        val intent = Intent(this, LlmProcessingService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }
    private fun captureAndMaybeProcess(packageName: String, postTime: Long, title: String, text: String) {
        serviceScope.launch {
            try {
                saveToEncryptedVault(packageName, postTime, title, text)  // finishes first
                notifyCaptured()                                           // only after a successful save
                if (processImmediately) {

                    if (processImmediately) startProcessingService()
                }
            } catch (e: CancellationException) {
                throw e   // let coroutine cancellation pass through
            } catch (t: Throwable) {
                Log.e("BankListener", "Capture/process failed", t)
            }
        }
    }
    private fun notifyCaptured() {
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return

        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CAPTURE_CHANNEL_ID, "Captured transactions", NotificationManager.IMPORTANCE_LOW)
            )
        }

// 1. Create an Intent targeting your MainActivity with a routing instruction
        val intent = Intent(this, MainActivity::class.java).apply {
            // Prevents creating a duplicate instance if the app is already open
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("NAVIGATE_TO", "Transactions")
        }

// 2. Wrap it in a PendingIntent
        val pendingIntent = PendingIntent.getActivity(
            this,
            CAPTURE_NOTIFICATION_ID, // Use a unique request code so extras aren't overwritten
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

// 3. Attach it to your notification
        val notification = NotificationCompat.Builder(this, CAPTURE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Transaction captured")
            .setContentText("Saved for processing")
            .setContentIntent(pendingIntent) // <-- Triggers on tap
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()

        manager.notify(CAPTURE_NOTIFICATION_ID, notification)
    }
    @Volatile private var processImmediately = false

    private fun loadSettings() {
        val root = try {
            prefs.getString("app_settings_json", null)?.let { JSONObject(it) }
        } catch (t: Throwable) {
            null
        }
        val array = root?.optJSONArray("ignoredApps")
        ignoredApps = buildSet {
            if (array != null) {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        processImmediately = root?.optBoolean("processNow", false) ?: false
    }
    override fun onListenerConnected() {
        super.onListenerConnected()
        prefs = applicationContext.getSharedPreferences("nemebudget_prefs", MODE_PRIVATE)
        loadSettings()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        Log.d("BankListener", "Service Connected! Monitoring for bank alerts.")
    }


    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w("BankListener", "Listener disconnected by system. Requesting rebind.")
            try {
                val component = ComponentName(applicationContext, BankNotificationListenerService::class.java)
                requestRebind(component)
                Log.i("BankListener", "Rebind request submitted for notification listener.")
            } catch (t: Throwable) {
                Log.e("BankListener", "Failed to request listener rebind.", t)
            }
    }
    override fun onDestroy() {
        if (::prefs.isInitialized) prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Returns a dedup key for a notification.
     * Uses (packageName, text) as the identifier — title is excluded because some
     * banks send identical text with slightly different titles across retries.
     */
    private fun dedupKey(packageName: String, text: String): String {
        return "$packageName|$text"
    }

    /**
     * Checks if this notification is a duplicate of one seen recently.
     * Returns true if the notification should be skipped.
     */
    private fun isDuplicate(packageName: String, text: String, postTime: Long): Boolean {
        val key = dedupKey(packageName, text)
        val lastSeen = seenNotifications[key]
        if (lastSeen != null && (postTime - lastSeen) < DUPLICATE_WINDOW_MS) {
            return true
        }
        seenNotifications[key] = postTime

        // Clean up stale entries to prevent unbounded growth
        val cutoff = postTime - DUPLICATE_WINDOW_MS * 2
        seenNotifications.keys.removeIf { seenNotifications[it]!! < cutoff }

        return false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return

        val packageName = sbn.packageName
        val notification = sbn.notification
        val extras = notification.extras
        if (packageName in ignoredApps) return
        val title = extras.getString(Notification.EXTRA_TITLE) ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (packageName == applicationContext.packageName &&
                sbn.notification.channelId != TEST_CHANNEL_ID
            ) return
        }

        // Deduplication check
        if (isDuplicate(packageName, text, sbn.postTime)) {
            Log.d("BankListener", "Duplicate detected, skipping: $packageName")
            return
        }

        Log.d("BankListener", "Intercepted from: $packageName | Title: $title")

        // 2. Optimized SMS Filtering
        // If it's a messaging app, we only proceed if the sender (Title) looks like a bank code.

        // 3. Strict transactional filter
        // Shared strict gate: only persist high-confidence transaction candidates.
        val gate = TransactionalNotificationGate.evaluate(title = title, text = text)
        if (gate.passed) {
            Log.d("BankListener", "Match found! Saving to encrypted database.")
            captureAndMaybeProcess(packageName, sbn.postTime, title, text)
        } else {
            Log.d("BankListener", "Skipped at scan-time gate: ${gate.reason}")
        }
    }

    private suspend fun saveToEncryptedVault(packageName: String, postTime: Long, title: String, text: String) {
        val dao = AppDatabase.getDatabase(applicationContext).rawNotificationDao()
        dao.insert(
            RawNotification(
                packageName = packageName,
                postTimeMillis = postTime,
                title = title,
                text = text
            )
        )
        Log.d("BankListener", "Notification encrypted and secured.")
    }
}
