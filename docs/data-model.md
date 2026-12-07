# Data Models

## Database Schema

### AppDatabase (Version 4)

```
@Database(entities = [RawNotification, TransactionEntity], version = 4)
```

#### Table: `raw_notifications`

| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | INTEGER | PRIMARY KEY AUTOINCREMENT | Unique notification ID |
| `packageName` | TEXT | NOT NULL | App that sent the notification |
| `postTimeMillis` | INTEGER | NOT NULL | Notification arrival timestamp |
| `title` | TEXT | NOT NULL | Notification title |
| `text` | TEXT | NOT NULL | Notification body (encrypted at rest) |
| `processed` | INTEGER | DEFAULT 0 | 0 = pending, 1 = processed |
| `errorMessage` | TEXT | NULL | Failure reason if processing failed |

**Lifecycle:** `insert()` → `markAsProcessed()` / `markAsFailed()` → retained until `wipeAll()`

#### Table: `transactions`

| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | INTEGER | PRIMARY KEY AUTOINCREMENT | Unique transaction ID |
| `merchant` | TEXT | NOT NULL | Payee/store name |
| `amount` | REAL | NOT NULL | Transaction amount |
| `categoryId` | TEXT | NOT NULL | Category identifier |
| `categoryLabel` | TEXT | NOT NULL | Human-readable category name |
| `categoryEmoji` | TEXT | NOT NULL | Category icon |
| `date` | INTEGER | NOT NULL | Transaction timestamp |
| `isAiParsed` | INTEGER | NOT NULL | 0 = manual, 1 = AI-extracted |
| `confidence` | REAL | NOT NULL | Extraction confidence (0.0–1.0) |
| `rawNotificationText` | TEXT | NOT NULL | Original notification text |

**Lifecycle:** Inserted by LLM pipeline or manual entry → updated via edit → soft-deleted on category removal

### Schema Migrations

#### v1 → v2
- Added `processed` (INTEGER DEFAULT 0) to `raw_notifications`
- Added `errorMessage` (TEXT) to `raw_notifications`
- Created `transactions` table with `type` column (EXPENSE/INCOME)

#### v2 → v3
- Dropped `type` column from `transactions` (recreate-and-migrate pattern)

#### v3 → v4
- Added `categoryId` (TEXT, NOT NULL) to `transactions`
- Added `categoryEmoji` (TEXT, NOT NULL) to `transactions`
- Defaults: `UNSPECIFIED` / `?` for existing rows

### Encryption

**EncryptionManager** uses a two-layer approach:
1. **Database passphrase:** 256-bit random value via `SecureRandom`
2. **KeyStore encryption:** AES/GCM/NoPadding with hardware-backed key (alias: `NemeBudgetDatabaseKey`)

The encrypted passphrase and IV are stored in SharedPreferences (`secure_db_prefs`). The database file (`nemebudget_secure.db`) is encrypted at rest via SQLCipher.

## Domain Models

### Transaction

```kotlin
data class Transaction(
    val id: Int = 0,
    val merchant: String,
    val amount: Double,
    val category: CategoryDefinition,
    val date: Long,
    val isAiParsed: Boolean,
    val confidence: Float,
    val rawNotificationText: String,
    val type: TransactionType = TransactionType.EXPENSE
)
```

**Extension functions:**
- `TransactionEntity.toDomain(settings: AppSettings): Transaction` — resolves categories from settings
- `Transaction.toEntity(): TransactionEntity` — persists domain to DB

### CategoryDefinition

```kotlin
data class CategoryDefinition(
    val id: String,
    val label: String,
    val emoji: String,
    val isCustom: Boolean = false
)
```

**Constants:**
- `UNCATEGORIZED` — singleton fallback category (id: `"uncategorized"`, label: `"Uncategorized"`, emoji: `"?"`)

### Budget

```kotlin
data class Budget(
    val id: String,
    val label: String,
    val emoji: String,
    val spent: Double,
    val limit: Double,
    val isCustom: Boolean
)
```

**Note:** Budgets are computed, not stored. The `limit` comes from `customBudgetCategories` in settings; `spent` is derived from transactions in the current period.

### CustomBudgetCategory

```kotlin
data class CustomBudgetCategory(
    val id: String,
    val label: String,
    val emoji: String,
    val limit: Double
)
```

**Storage:** Serialized in `app_settings_json` under `customBudgetCategories` key. IDs are UUIDs (`UUID.randomUUID().toString()`).

### RuleDefinition

```kotlin
data class RuleDefinition(
    val id: String,
    val matchField: RuleField,
    val query: String,
    val targetCategory: String,
    val action: RuleAction,
    val forcedMerchant: String? = null
)
```

**Fields:**
- `matchField`: `MERCHANT` or `RAW_TEXT` — where to look for the query
- `query`: The search string (case-insensitive substring match)
- `targetCategory`: Category label to apply (for `SET_CATEGORY` action)
- `action`: `SET_CATEGORY`, `SET_MERCHANT`, or `IGNORE`
- `forcedMerchant`: Merchant name to set (for `SET_MERCHANT` action)

**`displayLabel()`:** Human-readable rule description (e.g., `"Set category to Dining when merchant contains Starbucks"`)

**Legacy format support:** Old rules were stored as strings (`"Starbucks > Dining"`). Both formats are parsed during settings load.

### RuleField (Enum)

```kotlin
enum class RuleField { MERCHANT, RAW_TEXT }
```

### RuleAction (Enum)

```kotlin
enum class RuleAction { SET_CATEGORY, SET_MERCHANT, IGNORE }
```

### RejectedNotification

```kotlin
data class RejectedNotification(
    val id: Int,
    val title: String,
    val text: String,
    val errorMessage: String,
    val postTimeMillis: Long
)
```

**Source:** Raw notifications where `processed = 1 AND errorMessage IS NOT NULL`.

### ModelStatus

```kotlin
data class ModelStatus(
    val isDownloaded: Boolean,
    val downloadProgress: Float,
    val modelSizeLabel: String
)
```

**Source:** `LlmPipeline.isModelInstalled()` checks for the `.litertlm` file in internal storage.

### AppSettings

```kotlin
data class AppSettings(
    val ignoredApps: Set<String> = emptySet(),
    val customRules: List<RuleDefinition> = emptyList(),
    val customBudgetCategories: List<CustomBudgetCategory> = emptyList(),
    val hiddenCategoryIds: Set<String> = emptySet(),
    val periodConfig: BudgetPeriodConfig = BudgetPeriodConfig.Monthly,
    val processNow: Boolean = false
)
```

**Storage:** Single JSON string in SharedPreferences under key `app_settings_json`.

### ProcessingState (Sealed)

```kotlin
sealed interface ProcessingState {
    object Idle : ProcessingState
    data class Processing(
        val processedCount: Int,
        val totalCount: Int,
        val currentItemLabel: String?
    ) : ProcessingState
    data class Success(
        val processedCount: Int,
        val completedAtMillis: Long
    ) : ProcessingState
    data class Error(val message: String) : ProcessingState
}
```

**Purpose:** Tracks batch processing progress in the Settings UI.

### TransactionType (Enum)

```kotlin
enum class TransactionType { EXPENSE, INCOME }
```

### BudgetPeriodConfig (Sealed)

```kotlin
sealed class BudgetPeriodConfig {
    object Monthly : BudgetPeriodConfig()
    object SemiMonthly : BudgetPeriodConfig()  // 1st–14th, 15th–end
    data class Weekly(val startDayOfWeek: Int) : BudgetPeriodConfig()
    data class Biweekly(val anchorMillis: Long) : BudgetPeriodConfig()
}
```

**Computation:** `periodContaining(config, referenceMillis)` calculates the BudgetPeriod containing the reference date.

### BudgetPeriod

```kotlin
data class BudgetPeriod(
    val config: BudgetPeriodConfig,
    val startMillis: Long,
    val endMillis: Long
)
```

**Methods:**
- `label()`: Human-readable period label
- `next()`: Returns the next period
- `previous()`: Returns the previous period

### CategoryPresentation

```kotlin
data class CategoryPresentation(
    val label: String,
    val emoji: String
)
```

**Purpose:** Simplified category representation for UI-only use (no id, no isCustom).

## Settings Serialization

The `AppSettings` object is serialized to/from JSON in SharedPreferences. Key mappings:

| JSON Key | Type | Description |
|----------|------|-------------|
| `ignoredApps` | `["pkg1", "pkg2", ...]` | Package names to skip |
| `customRules` | `[RuleDefinition, ...]` | User-defined categorization rules |
| `processImmediately` | `Boolean` | Process notifications immediately |
| `customBudgetCategories` | `[CustomBudgetCategory, ...]` | User-defined budget categories with limits |
| `periodConfig.type` | `"MONTHLY" \| "SEMI_MONTHLY" \| "WEEKLY" \| "BIWEEKLY"` | Budget period type |
| `periodConfig.startDayOfWeek` | `Int` (Weekly only) | Starting day for weekly periods |
| `periodConfig.anchorMillis` | `Long` (Biweekly only) | Anchor date for biweekly periods |
| `hiddenCategoryIds` | `["id1", "id2", ...]` | Category IDs to hide from UI |

**Helper functions on `AppSettings`:**
- `allCategoryOptions()` — returns all custom categories
- `activeCategoryOptions()` — returns categories excluding hidden ones
- `transactionCategoryOptions()` — alias for `activeCategoryOptions()`
- `resolveCategoryById(id)` — finds category by ID across all categories
- `resolveCategoryByLabel(label)` — finds category by label (case-insensitive)
- `resolveActiveCategoryById(id)` — resolves only visible categories
- `resolveActiveCategoryByLabel(label)` — resolves only visible categories by label

## SharedPreferences Structure

| Key | Type | Purpose |
|-----|------|---------|
| `app_settings_json` | JSON string | All app settings (see above) |
| `nemebudget_prefs` | — | General preferences (`onboarding_completed`: Boolean) |
| `secure_db_prefs.encrypted_passphrase` | String | AES-GCM encrypted database passphrase |
| `secure_db_prefs.iv` | String | Initialization vector for passphrase decryption |
| `model_fingerprint` | String | Model file size hash for change detection |
