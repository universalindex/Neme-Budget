# Architecture

## System Overview

NemeBudget is a single-module Android application with a layered architecture that processes bank notifications through an on-device LLM pipeline.

```
┌─────────────────────────────────────────────────────────────────────┐
│                        UI Layer (Compose)                           │
│  Dashboard  │  Transactions  │  Budgets  │  Settings                 │
│  └── ViewModels (DashboardViewModel, TransactionsViewModel, etc.)   │
│      └── AppRepository (interface)                                 │
├─────────────────────────────────────────────────────────────────────┤
│                      Repository Layer                               │
│  RealRepository ──┬── AppDatabase (Room + SQLCipher)                │
│                   └── LlmPipeline (Google litertlm)                 │
├─────────────────────────────────────────────────────────────────────┤
│                     Services & Pipeline                             │
│  BankNotificationListenerService                                    │
│  TransactionalNotificationGate (regex filter)                       │
│  RuleEngine (typed rule matching)                                   │
└─────────────────────────────────────────────────────────────────────┘
```

## Layer Responsibilities

### 1. UI Layer
- **Screens:** DashboardScreen, TransactionsScreen, BudgetsScreen, SettingsScreen, OnboardingScreens, ManageRulesScreen, ResolveErrorScreen, EmptyScreen
- **Navigation:** Single MainActivity with NavHost managing 6 routes (4 bottom nav + 2 secondary)
- **Theme:** Material 3 with dynamic colors (Android 12+), dark mode support
- **Pattern:** Each screen is a Composable function receiving data via StateFlow from its ViewModel

### 2. ViewModel Layer
- **DashboardViewModel:** Period-aware transaction queries, spending-by-category aggregation, safe-to-spend calculation
- **TransactionsViewModel:** Search/filter, CRUD operations, rule creation on category edits, error resolution
- **BudgetsViewModel:** Budget computation, period navigation, custom category management
- **SettingsViewModel:** Settings mutations, model status, batch processing with progress tracking
- **Shared:** All ViewModels use `StateFlow`/`Flow` for reactive data, `viewModelScope` for coroutines

### 3. Repository Layer
- **AppRepository (interface):** Contract defining all data operations
- **RealRepository (implementation):** 686 lines connecting Room DAOs, LLM pipeline, and SharedPreferences
- **Key patterns:**
  - Settings stored as JSON in SharedPreferences (atomic read/write)
  - All repository methods return `Flow` for reactive updates
  - Processing mutex prevents concurrent LLM calls

### 4. Database Layer
- **AppDatabase:** Room database with SQLCipher encryption (version 4, 3 migrations)
- **EncryptionManager:** Hardware-backed AES-GCM encryption of database passphrase via AndroidKeyStore
- **Tables:** `raw_notifications` (intercepted notifications), `transactions` (parsed transactions)

### 5. Services & Pipeline
- **BankNotificationListenerService:** Background service intercepting all notifications, filtering via TransactionalNotificationGate, persisting to encrypted DB
- **TransactionalNotificationGate:** Regex-based pre-filter checking for money signals, transaction actions, and conversational noise
- **RuleEngine:** Applies user-defined rules (set category, set merchant, ignore) to LLM output
- **LlmPipeline:** Wraps Google LiteRT engine, manages model lifecycle, handles extraction with retry and verification

## Data Flow

### Notification Processing (Primary Flow)
```
Bank Notification Arrives
  ↓
BankNotificationListenerService.onNotificationPosted()
  ↓
TransactionalNotificationGate.evaluate()
  ├── blank_notification → skip
  ├── no_money_signal → skip
  ├── no_transaction_action_signal → skip
  └── conversation_or_email_without_bank_context → skip
  ↓ (if passed)
RawNotificationDao.insert()  ← encrypted at rest
  ↓
(if processNow enabled)
RealRepository.processPendingNotifications()
  ├── TransactionalNotificationGate (re-check)
  ├── RuleEngine.ignore check
  ├── LlmPipeline.extractWithRetry() (max 3 attempts)
  │   ├── generateJson() → LiteRT engine
  │   └── processAndVerify() → validate merchant/amount/category
  ├── Verify: merchant in text + amount in text + category in allowed list
  ├── Verified → insert Transaction (confidence 0.95)
  ├── Partially verified → insert UNCATEGORIZED (confidence 0.45)
  └── Failed → markAsFailed() → rejected notification queue
  ↓
RawNotificationDao.markAsProcessed()
  ↓
UI observes Flow → displays updated data
```

### Budget Calculation Flow
```
Settings.customBudgetCategories (SharedPreferences JSON)
  ← combined with ←
Transactions from Room DB (filtered by current period)
  ↓
groupBy(category.id) → sum(amounts)
  ↓
map to Budget objects (spent vs. user-defined limit)
  ↓
UI renders progress bars with color coding
```

### Rule Learning Flow (Human-in-the-Loop)
```
User edits transaction category
  ↓
TransactionsViewModel.saveEdit(original, updated)
  ↓
if category changed:
  → Create RuleDefinition(merchant → newCategory)
  → Check for existing conflicting rule
  → If none: append to settings.customRules
    → persistSettings() → write to SharedPreferences
  ↓
Future transactions with same merchant auto-categorized
```

## Key Design Decisions

### 1. Settings as JSON in SharedPreferences
Budget categories, rules, ignored apps, and period config are all serialized into a single JSON string (`app_settings_json`). This avoids schema migrations for settings changes but means all settings are read/written atomically.

**Trade-offs:**
- ✅ No schema migrations for settings structure changes
- ✅ Atomic updates prevent partial writes
- ❌ Entire settings blob must be re-parsed on every read
- ❌ Cannot query individual settings fields efficiently

### 2. Singleton LLM Engine
The `Engine` instance is shared across all calls via synchronized access. It persists in memory until `LlmPipeline.shutdown()` is called.

**Trade-offs:**
- ✅ Avoids reload lag on subsequent extractions
- ✅ Single memory allocation for the model
- ❌ Must handle memory pressure manually (25% threshold check)
- ❌ Shutdown affects all callers

### 3. Confidence-Based Transaction Quality
- **0.95:** Fully verified (merchant, amount, and category all confirmed in raw text)
- **0.45:** Partially verified (merchant/amount found but full verification failed)
- **1.0:** Manual entry (user-created, always verified)
- **0.85:** Resolved from error queue (manually corrected rejected notification)

### 4. Raw Notification Retention
Notifications are marked as processed but not deleted from the database (except on wipe). The `errorMessage` column stores failure reasons for the error queue.

**Rationale:** Retaining raw notifications allows users to review the original notification context when resolving errors.

### 5. Category Normalization
The LLM can return category names with different casing. `normalizeCategory()` performs case-insensitive matching and supports single-character prefix disambiguation (e.g., "D" matches "Dining" if no other category starts with "D").

## Component Diagram

```
MainActivity
├── NavHost
│   ├── DashboardScreen ← DashboardViewModel ← AppRepository ← AppDatabase
│   ├── TransactionsScreen ← TransactionsViewModel ← AppRepository ← AppDatabase
│   ├── BudgetsScreen ← BudgetsViewModel ← AppRepository ← AppDatabase
│   ├── SettingsScreen ← SettingsViewModel ← AppRepository ← AppDatabase
│   ├── ManageRulesScreen ← SettingsViewModel
│   └── ResolveErrorScreen ← TransactionsViewModel
├── NemeApp
│   ├── pipeline (LlmPipeline)
│   ├── repository (RealRepository)
│   └── periodNavigator (PeriodNavigator)
└── BankNotificationListenerService
    ├── TransactionalNotificationGate
    ├── RuleEngine
    └── RawNotificationDao
```

## Module Structure

```
app/
├── src/main/java/com/example/nemebudget/
│   ├── db/                    ← Room entities, DAOs, EncryptionManager
│   ├── llm/                   ← LlmPipeline, RuleEngine
│   ├── model/                 ← Domain models (SharedModels.kt)
│   ├── notifications/         ← BankNotificationListenerService
│   ├── pipeline/              ← TransactionalNotificationGate
│   ├── repository/            ← AppRepository (interface), RealRepository
│   ├── ui/
│   │   ├── dashboard/         ← DashboardScreen
│   │   ├── navigation/        ← AppDestination
│   │   ├── screens/           ← All other screens
│   │   └── theme/             ← Color, Theme, Typography
│   └── viewmodel/             ← All ViewModels, PeriodNavigator, BudgetPeriod
├── src/main/AndroidManifest.xml
└── build.gradle.kts

model_weights/                  ← Asset pack for bundled LLM model
└── build.gradle.kts
```
