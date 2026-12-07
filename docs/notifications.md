# Notifications

## Notification Listener Service

### BankNotificationListenerService

**File:** `app/src/main/java/com/example/nemebudget/notifications/BankNotificationListenerService.kt` (188 lines)

**Package:** `com.example.nemebudget.notifications`

`NotificationListenerService` that runs continuously in the background, intercepting all notifications from all apps.

#### AndroidManifest Declaration

```xml
<service
    android:name=".notifications.BankNotificationListenerService"
    android:exported="false"
    android:label="NemeBudget"
    android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
    <intent-filter>
        <action android:name="android.service.notification.NotificationListenerService" />
    </intent-filter>
</service>
```

#### Lifecycle

| Callback | Description |
|----------|-------------|
| `onListenerConnected()` | Initialize: load SharedPreferences, read `ignoredApps` and `processImmediately` settings, register `OnSharedPreferenceChangeListener` |
| `onListenerDisconnected()` | Request rebind via `NotificationListenerService.requestRebind(this)` to reconnect |

#### Per-Notification Processing (`onNotificationPosted`)

```
onNotificationPosted(sbn: StatusBarNotification)
  ↓
1. Skip if sbn.packageName in ignoredApps
2. Skip if sbn.packageName == our app (unless from test_bank_channel)
3. Extract:
   ├── title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
   └── text = sbn.notification.extras.getCharSequence(Notification.EXTRA_TEXT)
4. Evaluate: TransactionalNotificationGate.evaluate(title, text)
5. If gate passes:
   ├── RawNotificationDao.insert(
   │     packageName, postTimeMillis, title, text, processed=0
   │   )
   ├── Post "Transaction captured" notification
   └── If processNow: repo.processPendingNotifications()
```

#### Settings Hot-Reload

```kotlin
private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
    if (key == "app_settings_json") {
        // Reload ignoredApps and processNow from SharedPreferences
    }
}

// Registered in onListenerConnected()
prefs.registerOnSharedPreferenceChangeListener(settingsListener)

// Unregistered in onListenerDisconnected()
prefs.unregisterOnSharedPreferenceChangeListener(settingsListener)
```

#### Constants

```kotlin
private const val NOTIFICATION_CHANNEL_ID = "transaction_channel"
private const val TEST_NOTIFICATION_CHANNEL_ID = "test_bank_channel"
private const val CAPTURED_NOTIFICATION_ID = 1001
private const val DUPLICATE_WINDOW_MS = 2 * 60 * 1000L  // 2 minutes
```

---

## TransactionalNotificationGate

### TransactionalNotificationGate

**File:** `app/src/main/java/com/example/nemebudget/pipeline/TransactionalNotificationGate.kt` (69 lines)

**Package:** `com.example.nemebudget.pipeline`

Regex-based pre-filter that determines if a notification is likely a transaction alert. Used at two points:
1. **Notification arrival** — in `BankNotificationListenerService.onNotificationPosted()`
2. **Batch processing** — re-evaluated in `RealRepository.processPendingNotifications()` before LLM extraction

#### Evaluation Pipeline

```kotlin
fun evaluate(title: String?, text: String?): Decision
```

**Step 1: Blank Check**
```kotlin
if (title.isNullOrBlank() && text.isNullOrBlank()) {
    return Decision(false, DecisionReason.blank_notification)
}
```

**Step 2: Money Signal**
```kotlin
private val MONEY_SIGNAL_REGEX = Regex(
    """(\$|€|£|¥|₹|₩|USD|EUR|GBP|JPY|KRW|amount|charge|spent|payment|balance|total|cost)""",
    RegexOption.IGNORE_CASE
)
```
Returns `false` if no money signal found.

**Step 3: Transaction Action**
```kotlin
private val TRANSACTION_ACTION_REGEX = Regex(
    """(spent|purchased|charged|paid|debit|credit|withdrawal|deposit|received|sent|transfer|refund|autopay|payment|purchase|transaction|order|receipt)""",
    RegexOption.IGNORE_CASE
)
```
Returns `false` if no transaction action found.

**Step 4: Anti-Conversation Filter**
```kotlin
private val CONVERSATION_MARKERS = listOf(
    "re:", "fw:", "sent from my iphone", "sent from my ipad",
    "via email", "from: ", "to: ", "cc: ", "bcc: "
)

private val BANK_CONTEXT_WORDS = listOf(
    "card", "account", "bank", "visa", "chase", "wells fargo",
    "bofa", "bank of america", "citibank", "capital one",
    "discover", "mastercard", "amex", "american express",
    "savings", "checking", "balance", "statement", "routing",
    "routing number", "ach", "wire", "branch"
)
```

If any conversation marker is found AND no bank context word is found:
```kotlin
return Decision(false, DecisionReason.conversation_or_email_without_bank_context)
```

#### Decision Types

```kotlin
data class Decision(
    val passed: Boolean,
    val reason: DecisionReason
)

enum class DecisionReason {
    blank_notification,
    no_money_signal,
    no_transaction_action_signal,
    conversation_or_email_without_bank_context,
    passed
}
```

#### Design Rationale

The gate uses a three-condition AND logic:
- **Money signal** — ensures the notification contains financial data
- **Transaction action** — ensures the notification describes a financial event
- **Anti-conversation** — prevents email forwards and chat messages from being processed

This is intentionally conservative — false negatives (missing a real transaction) are preferred over false positives (processing a non-transaction).

---

## Test Notification

### MainActivity Helper

```kotlin
private fun sendTestNotification() {
    val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
        TEST_NOTIFICATION_CHANNEL_ID,
        "Test Bank Notifications",
        NotificationManager.IMPORTANCE_DEFAULT
    )
    notificationManager.createNotificationChannel(channel)

    val notification = NotificationCompat.Builder(this, TEST_NOTIFICATION_CHANNEL_ID)
        .setContentTitle("Test Transaction")
        .setContentText("Your payment of $25.00 was charged at Starbucks.")
        .setSmallIcon(R.drawable.ic_notification)
        .setAutoCancel(true)
        .build()

    notificationManager.notify(TEST_NOTIFICATION_ID, notification)
}
```

**Purpose:** Trigger `onNotificationPosted()` with a known notification for debugging the notification listener pipeline. The test notification uses `TEST_NOTIFICATION_CHANNEL_ID` so it passes the "skip own app" check in `BankNotificationListenerService`.

---

## Notification Flow Summary

```
1. Bank app posts notification
   ↓
2. Android delivers to BankNotificationListenerService.onNotificationPosted()
   ↓
3. Filter chain:
   ├── ignoredApps check → skip if matched
   ├── self-app check → skip unless test channel
   ├── TransactionalNotificationGate.evaluate()
   │   ├── blank? → skip
   │   ├── money signal? → skip if no
   │   ├── transaction action? → skip if no
   │   └── conversational without bank context? → skip if yes
   ↓ (if passed)
4. RawNotificationDao.insert() → encrypted at rest
   ↓
5. Post "Transaction captured" notification to user
   ↓
6. If processNow:
   ├── RealRepository.processPendingNotifications()
   │   ├── TransactionalNotificationGate (re-check)
   │   ├── RuleEngine (ignore check)
   │   ├── LlmPipeline.extractWithRetry()
   │   │   ├── generateJson() → LiteRT engine
   │   │   └── processAndVerify() → validate
   │   ├── Insert Transaction (confidence 0.95 or 0.45)
   │   └── RawNotificationDao.markAsProcessed()
   ↓ (if not processNow)
7. Batch processing triggered:
   ├── Manual "Process Now" button in Settings
   └── processOnAppOpenIfNeeded() on app launch
```
