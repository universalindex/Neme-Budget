# API Reference

## Repository Layer

### AppRepository (Interface)

**File:** `app/src/main/java/com/example/nemebudget/repository/AppRepository.kt`

Contract between ViewModels and data sources. All transaction/budget methods return `Flow` for reactive updates.

#### Transactions

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getAllTransactions()` | `Flow<List<Transaction>>` | All transactions, ordered by date DESC |
| `getTransactionsByDateRange(startMillis, endMillis)` | `Flow<List<Transaction>>` | Transactions within period bounds |
| `addTransaction(transaction: Transaction)` | `suspend fun` | Insert a new transaction |
| `updateTransaction(transaction: Transaction)` | `suspend fun` | Update an existing transaction |
| `deleteTransaction(id: Int)` | `suspend fun` | Delete a transaction by ID |

#### Budgets

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getBudgets()` | `Flow<List<Budget>>` | Computed budgets (spent vs. limit) for current period |
| `upsertBudget(budget: Budget)` | `suspend fun` | Update or create a budget category (updates settings JSON) |
| `addCustomBudgetCategory(label, emoji, limit)` | `suspend fun` | Add a new custom budget category |
| `updateBudgetCategoryMeta(budgetId, label, emoji)` | `suspend fun` | Update label/emoji of a budget category |
| `deleteCustomBudgetCategory(budgetId)` | `suspend fun` | Hard delete a custom budget category |
| `softDeleteBudgetCategory(budgetId)` | `suspend fun` | Soft delete — reassigns transactions to UNCATEGORIZED |

#### Settings

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getSettings()` | `Flow<AppSettings>` | Current app settings |
| `saveSettings(settings: AppSettings)` | `suspend fun` | Persist settings to SharedPreferences JSON |

#### Notifications

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getPendingNotificationCount()` | `Flow<Int>` | Count of unprocessed raw notifications |
| `processPendingNotifications(limit, onProgress)` | `suspend fun Int` | Process unprocessed notifications, returns count processed. `onProgress` callback provides (done, all, currentItemLabel) |

#### Rejected Notifications

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getRejectedNotifications()` | `Flow<List<RejectedNotification>>` | Notifications where processing failed |
| `addRejectedNotification(title, text, errorMessage, postTimeMillis)` | `suspend fun` | Add a rejected notification to the error queue |
| `updateRejectedNotification(id, title, text, reason)` | `suspend fun` | Update error details for a rejected notification |
| `deleteRejectedNotification(id)` | `suspend fun` | Remove a rejected notification |

#### Model Status

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getModelStatus()` | `Flow<ModelStatus>` | Current model installation status |
| `refreshModelStatus()` | `suspend fun` | Re-check model file and update status |

#### Utilities

| Method | Return Type | Description |
|--------|-------------|-------------|
| `getTotalTransactionCount()` | `suspend fun Int` | Total transaction count in database |
| `wipeAllData()` | `suspend fun` | Clear all Room tables and SharedPreferences |
| `exportToCsv()` | `suspend fun String` | CSV export of all transactions |

---

### RealRepository Implementation

**File:** `app/src/main/java/com/example/nemebudget/repository/RealRepository.kt` (686 lines)

#### Settings Management

**Internal state:**
```kotlin
private val settingsFlow = MutableStateFlow<AppSettings>(AppSettings())
```

**`loadAppSettingsFromPrefs()`** — Deserializes JSON from `app_settings_json` SharedPreferences key into `AppSettings`. Handles legacy rule string format (`"query > category"`).

**`persistSettings()`** — Serializes `AppSettings` to JSON and writes to `app_settings_json`.

**Settings hot-reload:** Combined with `TransactionDao.getAllTransactions()` Flow for reactive UI updates when settings change.

#### Core Processing: `processPendingNotifications(limit, onProgress)`

```kotlin
suspend fun processPendingNotifications(
    limit: Int = 10,
    onProgress: (processed: Int, total: Int, currentItemLabel: String?) -> Unit = { _, _, _ -> }
): Int
```

**Flow:**
1. Acquire `processingMutex` — prevents concurrent processing
2. Fetch unprocessed notifications via `RawNotificationDao.getUnprocessedRawNotifications(limit)`
3. For each notification:
   - Re-evaluate `TransactionalNotificationGate` — skip if failed
   - Check IGNORE rules via `RuleEngine` — skip if matched
   - Call `llmPipeline.extractWithRetry(rawNotification, maxAttempts = 3)`
   - Check IGNORE rules on extracted merchant — skip if matched
   - Validate: merchant != "Error" AND amount > 0 — reject if failed
   - If verified → insert as Transaction with confidence 0.95
   - If not verified but recoverable → insert as UNCATEGORIZED with confidence 0.45
   - Call `onProgress(done, all, current)`
   - Call `RawNotificationDao.markAsProcessed()` or `markAsFailed()`
4. Call `refreshModelStatus()` after processing completes
5. Release mutex
6. Return total processed count

#### Budget Computation: `getBudgets()`

```kotlin
fun getBudgets(): Flow<List<Budget>>
```

**Flow:**
1. Combine `customBudgetCategories` from settings with transactions from `TransactionDao.getAllTransactions()`
2. Group transactions by `category.id`, sum amounts
3. Map to `Budget` objects with spent/limit comparison
4. Return as `Flow<List<Budget>>`

**Note:** Budget limits come from settings, not the database. The database only stores transactions.

#### CSV Export: `exportToCsv()`

```kotlin
suspend fun exportToCsv(): String
```

**Format:**
```
Date,Merchant,Amount,Category,AI Parsed,Confidence
2024-01-15,Starbucks,$4.50,Dining,Yes,0.95
2024-01-14,Walmart,$23.67,Groceries,Yes,0.95
```

- Header row with column names
- All transactions ordered by date DESC
- Date formatted as `yyyy-MM-dd`
- Confidence as float (0.0–1.0)

---

## ViewModels

### DashboardViewModel

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/DashboardViewModel.kt` (51 lines)

**Constructor:** `DashboardViewModel(repo: AppRepository, navigator: PeriodNavigator)`

#### Flows

| Property | Type | Description |
|----------|------|-------------|
| `currentPeriod` | `StateFlow<BudgetPeriod>` | Current budget period (from PeriodNavigator) |
| `transactions` | `StateFlow<List<Transaction>>` | Transactions for current period |
| `spendingByCategory` | `StateFlow<Map<CategoryDefinition, Double>>` | Total spending per category |
| `safeToSpend` | `StateFlow<Double>` | Total limits minus total spent |

#### Actions

| Method | Description |
|--------|-------------|
| `previousPeriod()` | Navigate to previous period |
| `nextPeriod()` | Navigate to next period |
| `jumpToDate(millis: Long)` | Jump to a specific date |

**Implementation detail:** `transactions` uses `flatMapLatest` on `currentPeriod` to re-query when period changes. `safeToSpend` uses `combine` to merge transactions with budget limits.

---

### TransactionsViewModel

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/TransactionsViewModel.kt` (154 lines)

**Constructor:** `TransactionsViewModel(repo: AppRepository)`

#### Flows

| Property | Type | Description |
|----------|------|-------------|
| `query` | `StateFlow<String>` | Search query (merchant filter) |
| `filter` | `StateFlow<CategoryDefinition?>` | Selected category filter (null = all) |
| `categoryOptions` | `StateFlow<List<CategoryDefinition>>` | Available categories from settings |
| `transactions` | `StateFlow<List<Transaction>>` | All transactions from repository |
| `filteredTransactions` | `StateFlow<List<Transaction>>` | Transactions filtered by query + category |
| `rejectedNotifications` | `StateFlow<List<RejectedNotification>>` | Error queue |

#### Actions

| Method | Description |
|--------|-------------|
| `onSearchQueryChanged(query: String)` | Update search query |
| `onFilterChanged(category: CategoryDefinition?)` | Update category filter |
| `saveEdit(original, updated)` | Update transaction; auto-creates rule if category changed |
| `addManualTransaction(merchant, amount, category)` | Insert manual transaction |
| `deleteTransaction(id: Int)` | Delete transaction (with undo via Snackbar) |
| `restoreTransaction(transaction: Transaction)` | Restore deleted transaction |
| `updateRejectedItem(id, title, text, reason)` | Update error details |
| `resolveRejectedAsTransaction(errorId, merchant, amount, category, rawNotificationText)` | Convert rejected notification to transaction |
| `deleteRejectedItem(id: Int)` | Remove from error queue |

**Rule auto-creation in `saveEdit()`:**
```kotlin
if (original.category.id != updated.category.id) {
    val newRule = RuleDefinition(
        id = "rule_${original.id}_${updated.category.id}_${merchant.lowercase()}",
        matchField = RuleField.MERCHANT,
        query = merchant,
        targetCategory = updated.category.label,
        action = RuleAction.SET_CATEGORY,
        forcedMerchant = null
    )
    if (!currentSettings.customRules.containsDuplicate(newRule)) {
        repo.saveSettings(currentSettings.copy(customRules = currentSettings.customRules + newRule))
    }
}
```

---

### BudgetsViewModel

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/BudgetsViewModel.kt` (50 lines)

**Constructor:** `BudgetsViewModel(repo: AppRepository, navigator: PeriodNavigator)`

#### Flows

| Property | Type | Description |
|----------|------|-------------|
| `currentPeriod` | `StateFlow<BudgetPeriod>` | Current budget period |
| `isCurrentPeriod` | `StateFlow<Boolean>` | Whether current period contains today |
| `budgets` | `StateFlow<List<Budget>>` | Computed budget data |

#### Actions

| Method | Description |
|--------|-------------|
| `upsertBudget(budget: Budget)` | Update or create budget |
| `addCustomCategory(label, emoji, limit)` | Add new custom budget category |
| `updateBudgetCategoryMeta(budgetId, label, emoji)` | Update category metadata |
| `softDeleteBudgetCategory(budgetId)` | Soft delete (reassigns transactions) |
| `previousPeriod()` | Navigate to previous period |
| `nextPeriod()` | Navigate to next period |
| `jumpToDate(millis: Long)` | Jump to specific date |
| `jumpToPresent()` | Jump to current period |

---

### SettingsViewModel

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/SettingsViewModel.kt` (182 lines)

**Constructor:** `SettingsViewModel(repo: AppRepository)`

#### Flows

| Property | Type | Description |
|----------|------|-------------|
| `settings` | `StateFlow<AppSettings>` | Current app settings |
| `modelStatus` | `StateFlow<ModelStatus>` | Model installation status |
| `pendingNotificationCount` | `StateFlow<Int>` | Unprocessed notification count |
| `processingState` | `StateFlow<ProcessingState>` | Batch processing progress |
| `isOptimizing` | `StateFlow<Boolean>` | Whether model optimization is running |
| `totalCount` | `StateFlow<Int>` | Total transaction count |

#### Known Spam Apps

```kotlin
val knownSpamApps: List<KnownApp> = listOf(
    KnownApp("Venmo", "com.venmo"),
    KnownApp("Cash App", "com.squareup.cash"),
    KnownApp("WhatsApp", "com.whatsapp"),
    KnownApp("PayPal", "com.paypal.android.p2pmobile"),
    KnownApp("Gmail", "com.google.android.gm")
)
```

#### Actions

| Method | Description |
|--------|-------------|
| `refreshModelStatus()` | Re-check model status |
| `setProcessNow(enabled: Boolean)` | Toggle immediate processing |
| `updatePeriodConfig(config: BudgetPeriodConfig)` | Change budget period type |
| `setIgnoredApp(packageName, ignored)` | Add/remove app from ignore list |
| `addCustomRule(rule: RuleDefinition)` | Add rule (duplicates prevented) |
| `removeCustomRule(rule: RuleDefinition)` | Remove rule |
| `wipeAll()` | Clear all data |
| `processNow()` | Trigger batch processing (limit 80) |
| `processOnAppOpenIfNeeded()` | Startup processing (limit 20, delayed 1.2s) |
| `exportCsv(onReady)` | Export CSV with callback |

**Processing logic:**
- `processNow()` — up to 80 notifications, no delay
- `processOnAppOpenIfNeeded()` — up to 20 notifications, 1.2s delay to let first frame settle
- `hasAttemptedStartupProcessing` flag prevents duplicate startup processing

---

## PeriodNavigator

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/PeriodNavigator.kt` (34 lines)

**Constructor:** `PeriodNavigator(repo: AppRepository, scope: CoroutineScope)`

Bridges settings changes to period calculations.

#### Flows

| Property | Type | Description |
|----------|------|-------------|
| `currentPeriod` | `StateFlow<BudgetPeriod>` | Current period based on settings + reference date |
| `isCurrentPeriod` | `StateFlow<Boolean>` | Whether today falls within current period |

#### Actions

| Method | Description |
|--------|-------------|
| `previous()` | Set reference to previous period start |
| `next()` | Set reference to next period start |
| `jumpToDate(millis: Long)` | Set reference to specific date |
| `jumpToPresent()` | Set reference to current time |

**Implementation:** `currentPeriod` is `combine(settings, _referenceMillis)` → `periodContaining()` → computed BudgetPeriod. All navigation methods update `_referenceMillis`.

---

## BudgetPeriod

**File:** `app/src/main/java/com/example/nemebudget/viewmodel/BudgetPeriod.kt` (96 lines)

### BudgetPeriodConfig (Sealed)

| Type | Description |
|------|-------------|
| `Monthly` | Full calendar month (1st–last day) |
| `SemiMonthly` | 1st–14th / 15th–end of month |
| `Weekly(startDayOfWeek)` | 7-day period starting on configurable day |
| `Biweekly(anchorMillis)` | 14-day period anchored to user-selected date |

### periodContaining(config, referenceMillis)

Computes the BudgetPeriod containing the reference date.

**Monthly:**
```kotlin
start = first day of month, 00:00:00.000
end = last day of month, 23:59:59.999
```

**SemiMonthly:**
```kotlin
if (day < 15):
    start = 1st, 00:00:00.000
    end = 14th, 23:59:59.999
else:
    start = 15th, 00:00:00.000
    end = last day, 23:59:59.999
```

**Weekly:**
```kotlin
while (dayOfWeek != startDayOfWeek): day -= 1
start = first day of week, 00:00:00.000
end = start + 6 days, 23:59:59.999
```

**Biweekly:**
```kotlin
daysSinceAnchor = floorDiv(currentMillis - anchorMillis, 86400000)
periodsElapsed = floorDiv(daysSinceAnchor, 14)
start = anchor + periodsElapsed * 14 days, 00:00:00.000
end = start + 13 days, 23:59:59.999
```

### BudgetPeriod Methods

| Method | Description |
|--------|-------------|
| `label()` | Human-readable label (full month name for Monthly, date range for others) |
| `next()` | Returns next period (`periodContaining(config, endMillis + 1000)`) |
| `previous()` | Returns previous period (`periodContaining(config, startMillis - 1000)`) |

---

## LlmPipeline

**File:** `app/src/main/java/com/example/nemebudget/llm/LlmPipeline.kt` (524 lines)

**Constructor:** `LlmPipeline(context: Context)`

#### Model Management

| Method | Return Type | Description |
|--------|-------------|-------------|
| `installModelFromUri(uri)` | `suspend fun Boolean` | Copy model file from content URI |
| `installModelFromBundledAssets()` | `suspend fun Boolean` | Extract model from APK assets |
| `isModelInstalled()` | `suspend fun Boolean` | Check if model file exists and is non-empty |
| `getBestLlmDevice()` | `String` | Probe for NPU/GPU/CPU support |
| `shutdown()` | `fun` | Close engine and free memory |

#### Extraction

| Method | Return Type | Description |
|--------|-------------|-------------|
| `extractWithRetry(rawNotification, maxAttempts)` | `ExtractionResult` | Extract transaction with retry logic (max 3 attempts) |

#### Category Management

| Method | Return Type | Description |
|--------|-------------|-------------|
| `loadCategoryCatalog()` | `List<CategoryDefinition>` | Read categories from settings |
| `allowedCategories()` | `List<String>` | Visible category labels |
| `normalizeCategory(input)` | `String?` | Case-insensitive match with prefix disambiguation |

---

## BankNotificationListenerService

**File:** `app/src/main/java/com/example/nemebudget/notifications/BankNotificationListenerService.kt` (188 lines)

`NotificationListenerService` running in background.

### Lifecycle

| Callback | Description |
|----------|-------------|
| `onListenerConnected()` | Load settings, register preference listener |
| `onListenerDisconnected()` | Request rebind to reconnect |

### Per-Notification Flow (`onNotificationPosted`)

1. Skip if package in `ignoredApps`
2. Skip own app notifications (except `test_bank_channel`)
3. Extract title + text from `StatusBarNotification`
4. Evaluate `TransactionalNotificationGate`
5. If passed: `RawNotificationDao.insert()`
6. Post "Transaction captured" confirmation notification
7. If `processImmediately`: trigger `repo.processPendingNotifications()`

### Settings Monitoring

`SharedPreferences.OnSharedPreferenceChangeListener` watches `app_settings_json` for changes to `ignoredApps` and `processImmediately`.

---

## TransactionalNotificationGate

**File:** `app/src/main/java/com/example/nemebudget/pipeline/TransactionalNotificationGate.kt` (69 lines)

Regex-based pre-filter for notifications.

### Evaluation Order

1. **Blank check** — reject if title and text are both empty
2. **Money signal** — check for currency symbols ($, €, £, ¥, ₹, ₩), codes (USD, EUR, etc.), or amount words with numbers
3. **Transaction action** — check for words like "spent", "charged", "purchase", "debit", "credit", "withdrawal", "deposit", "received", "sent", "transfer", "refund", "autopay"
4. **Anti-conversation filter** — if conversational markers present (re:, fw:, "sent from my iphone", etc.), requires bank context word (card, account, bank, visa, chase, etc.)

### Return Type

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

---

## RuleEngine

**File:** `app/src/main/java/com/example/nemebudget/llm/RuleEngine.kt` (37 lines)

### applyRuleDefinitions()

```kotlin
fun applyRuleDefinitions(
    rawNotification: RawNotification,
    merchant: String,
    transaction: ExtractedTransaction,
    rules: List<RuleDefinition>
): RuleApplicationResult
```

Iterates through rules in order, applies first match:
- `SET_CATEGORY` — update transaction category
- `SET_MERCHANT` — update transaction merchant
- `IGNORE` — return result with `shouldIgnore = true`

### ruleMatches()

```kotlin
fun ruleMatches(
    rule: RuleDefinition,
    rawNotification: RawNotification,
    merchant: String
): Boolean
```

Case-insensitive substring match on either merchant or raw notification text based on `rule.matchField`.
