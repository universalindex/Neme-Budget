# Development Guide

## Build Instructions

### Prerequisites

- **Android Studio** (latest stable)
- **JDK 11** — specified in `app/build.gradle.kts` (`compileOptions { sourceCompatibility = JavaVersion.VERSION_11 }`)
- **SDK 37** (compileSdk), **SDK 36** (targetSdk), **SDK 24** (minSdk)

### Building

```bash
# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease

# Run on connected device
./gradlew installDebug

# Clean build
./gradlew clean assembleDebug

# Run tests
./gradlew test
./gradlew connectedAndroidTest
```

### Model Weights

The `model_weights/` module is an Android Asset Pack with install-time delivery. The bundled model is packaged into the APK at build time.

```bash
# Build the asset pack
./gradlew :model_weights:assembleDebug
```

## Project Structure

```
app/
├── src/main/java/com/example/nemebudget/
│   ├── NemeApp.kt                    ← Application class, singleton providers
│   ├── MainActivity.kt               ← Entry point, navigation shell, onboarding
│   ├── db/
│   │   ├── AppDatabase.kt            ← Room database + SQLCipher, version 4
│   │   ├── EncryptionManager.kt      ← KeyStore-backed passphrase encryption
│   │   ├── RawNotification.kt        ← Entity: raw_notifications table
│   │   ├── RawNotificationDao.kt     ← DAO: intercepted notifications
│   │   ├── TransactionEntity.kt      ← Entity: transactions table
│   │   └── TransactionDao.kt         ← DAO: parsed transactions
│   ├── llm/
│   │   ├── LlmPipeline.kt            ← LiteRT engine wrapper, extraction, verification
│   │   ├── RuleEngine.kt             ← Typed rule matching
│   │   └── RegexRuleEngine.kt        ← Legacy placeholder
│   ├── model/
│   │   └── SharedModels.kt           ← Domain models, helper functions
│   ├── notifications/
│   │   └── BankNotificationListenerService.kt ← Notification listener
│   ├── pipeline/
│   │   └── TransactionalNotificationGate.kt   ← Regex pre-filter
│   ├── repository/
│   │   ├── AppRepository.kt          ← Interface contract
│   │   └── RealRepository.kt         ← Full implementation
│   ├── ui/
│   │   ├── dashboard/
│   │   │   └── DashboardScreen.kt    ← Dashboard UI
│   │   ├── navigation/
│   │   │   └── AppDestination.kt     ← Navigation routes
│   │   ├── screens/
│   │   │   ├── TransactionsScreen.kt
│   │   │   ├── BudgetsScreen.kt
│   │   │   ├── SettingsScreen.kt
│   │   │   ├── ManageRulesScreen.kt
│   │   │   ├── OnboardingScreens.kt
│   │   │   ├── ResolveErrorScreen.kt
│   │   │   └── EmptyScreen.kt
│   │   └── theme/
│   │       ├── Color.kt              ← Material 3 color tokens
│   │       ├── Theme.kt              ← NemeBudgetTheme composable
│   │       └── Type.kt               ← Typography
│   └── viewmodel/
│       ├── DashboardViewModel.kt
│       ├── TransactionsViewModel.kt
│       ├── BudgetsViewModel.kt
│       ├── SettingsViewModel.kt
│       ├── PeriodNavigator.kt        ← Period calculations
│       └── BudgetPeriod.kt           ← BudgetPeriodConfig sealed class
├── src/main/res/
│   ├── values/
│   │   ├── colors.xml                ← Legacy color resources
│   │   ├── strings.xml               ← "Neme Budget"
│   │   └── themes.xml                ← Theme.NemeBudget
│   ├── xml/
│   │   ├── backup_rules.xml          ← Full backup (disabled)
│   │   └── data_extraction_rules.xml ← Cloud backup (disabled)
│   └── ...
└── build.gradle.kts

model_weights/
└── build.gradle.kts                  ← Asset pack module
```

## Coding Conventions

### Kotlin Style

- **Coroutines:** All async operations use `viewModelScope.launch {}` or `suspend fun`
- **Flows:** Reactive data uses `StateFlow` (UI-facing) or `Flow` (internal)
- **State management in Compose:** `remember { mutableStateOf() }` for local UI state, `StateFlow` for ViewModel→UI data
- **Null safety:** Explicit nullable types (`String?`), safe calls (`?.`), and Elvis operator (`?:`)

### Compose Patterns

- **Bottom sheets:** `ModalBottomSheet` with `rememberModalBottomSheetState()`
- **Navigation:** `NavController` with typed sealed destinations (`AppDestination`)
- **Recomposition:** `collectAsStateWithLifecycle()` for Flow→State conversion
- **Modifiers:** Chain modifiers with `.`, use `Modifier.fillMaxSize()` / `Modifier.fillMaxWidth()` liberally

### Repository Pattern

- **Interface first:** `AppRepository` defines contract, `RealRepository` implements
- **Flow-based:** All read operations return `Flow` for reactive updates
- **Atomic settings:** All settings in single JSON blob — read, modify, write back atomically

### Database Conventions

- **Entity naming:** `RawNotification`, `TransactionEntity` (suffix `Entity` for DB entities)
- **Domain conversion:** Extension functions `toDomain()` and `toEntity()` for bidirectional conversion
- **DAO naming:** `RawNotificationDao`, `TransactionDao` with `get`, `insert`, `update`, `delete` prefixes
- **Migrations:** Schema changes use `Migration` objects with `dropColumn` / `addColumn` operations

## Key Dependencies

| Dependency | Version | Purpose |
|------------|---------|---------|
| `com.google.ai.edge.litertlm:litertlm-android` | 0.17.1 | On-device LLM inference |
| `androidx.room:room-runtime` | — | Type-safe database queries |
| `androidx.room:room-ktx` | — | Coroutines/Flow support |
| `androidx.room:room-compiler` | — | Compile-time query validation |
| `net.zetetic:sqlcipher-android` | — | AES-256 encrypted SQLite |
| `androidx.navigation:navigation-compose` | — | Compose navigation |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | — | ViewModel + Compose integration |
| `org.json` | stdlib | JSON parsing |

## Testing

### Unit Tests

```kotlin
// Example: RuleEngine test
@Test
fun `ruleMatches returns true for matching merchant`() {
    val rule = RuleDefinition(
        id = "test",
        matchField = RuleField.MERCHANT,
        query = "starbucks",
        targetCategory = "Dining",
        action = RuleAction.SET_CATEGORY
    )
    assertTrue(ruleMatches(rule, "Starbucks Latte"))
}
```

### Integration Tests

```bash
# Run all tests
./gradlew test

# Run Android instrumented tests
./gradlew connectedAndroidTest

# Run specific test class
./gradlew test --tests "com.example.nemebudget.llm.RuleEngineTest"
```

## Debugging

### Enable Debug-Only Features

The test notification generator and model device detection are only available in DEBUG builds. Check `BuildConfig.DEBUG` to gate debug-only code.

### Database Inspection

The encrypted database file is at:
```
/data/data/com.nemebudget.app/databases/nemebudget_secure.db
```

Extract with:
```bash
adb pull /data/data/com.nemebudget.app/databases/nemebudget_secure.db
```

Decrypt with SQLCipher:
```bash
sqlite3 nemebudget_secure.db
PRAGMA key = 'your_passphrase';
.tables
```

### LLM Engine Logs

The LiteRT engine logs to Android logcat. Filter with:
```bash
adb logcat | grep -i "litertlm\|engine\|llm"
```

### Notification Listener Debugging

1. Open Settings → Notifications → Notification access → NemeBudget
2. Use the test notification button in Settings (DEBUG only)
3. Check `RawNotificationDao.getUnprocessedCount()` in Settings stats
4. Check `getRejectedNotifications()` for failed extractions

## Common Tasks

### Adding a New Screen

1. Create Composable in `ui/screens/`
2. Add route to `AppDestination` sealed class
3. Add `composable()` to `NavHost` in `MainActivity`
4. Create ViewModel if needed (or reuse existing)
5. Add to bottom navigation if appropriate (update `bottomDestinations`)

### Adding a New Category

1. Add to `CategoryDefinition` list in `SharedModels.kt`
2. Update `allCategoryOptions()` helper function
3. Update emoji defaults in `TransactionEntity.toDomain()` if needed
4. Update system prompt in `LlmPipeline` to include new category

### Adding a New Rule Action

1. Add enum value to `RuleAction`
2. Update `RuleEngine.applyRuleDefinitions()` to handle new action
3. Add UI chip in `ManageRulesScreen` `AddRuleSheet`
4. Update `displayLabel()` in `RuleDefinition` if needed

### Changing Database Schema

1. Increment `version` in `@Database` annotation
2. Add `Migration` object with `onCreate()`/`onUpgrade()` operations
3. Add migration to `Builder.addMigrations()` in `AppDatabase.Companion.create()`
4. Update DAO methods if columns changed
5. Update entity classes if columns changed
6. Test migration with existing data

## Performance Considerations

### LLM Engine

- **Singleton pattern** avoids reload lag on subsequent extractions
- **Memory guard** prevents loading if available RAM < 25% of model size
- **Batch processing** limits to 10 notifications per batch to avoid ANR
- **Speculative decoding** enabled for faster inference

### Database

- **SQLCipher** adds encryption overhead (~10-20% slower than plain SQLite)
- **Batch inserts** used in processing loop to reduce I/O
- **Flow-based queries** avoid redundant database reads

### UI

- **LazyColumn/LazyRow** for all lists to avoid rendering off-screen items
- **collectAsStateWithLifecycle** prevents recomposition when screen is not visible
- **StateFlow** with `WhileSubscribed(5_000)` stops collection 5s after last subscriber

## Troubleshooting

### "Model not installed" on first launch

- Check that `model_weights` asset pack is included in APK
- Verify `LlmPipeline.isModelInstalled()` returns false
- User must import `.litertlm` file via file picker

### Notifications not being captured

1. Check Notification Listener is enabled in system settings
2. Check app is not in `ignoredApps`
3. Check `TransactionalNotificationGate` — use test notification to verify
4. Check `RawNotificationDao.getUnprocessedCount()` — should be > 0
5. Check logcat for `BankNotificationListenerService` logs

### LLM extraction failing

1. Check model is installed (`ModelStatus.isDownloaded`)
2. Check available memory (`hasEnoughAvailableMemory()`)
3. Check `getRejectedNotifications()` for error messages
4. Verify system prompt includes all allowed categories
5. Check `extractFirstCompleteJsonObject()` — LLM output may be malformed

### Budget not showing spending

1. Check `currentPeriod` matches transaction dates
2. Check `customBudgetCategories` in SharedPreferences
3. Check `getBudgets()` combines settings with transactions correctly
4. Verify category IDs match between transactions and budget categories
