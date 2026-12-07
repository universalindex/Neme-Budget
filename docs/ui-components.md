# UI Components

## Screens

### DashboardScreen (`ui/dashboard/DashboardScreen.kt`)

**Package:** `com.example.nemebudget.ui.dashboard` (note: typo — `dashboarda` in source)

**Inputs:** `DashboardViewModel` data via StateFlow

**Layout hierarchy:**
```
Scaffold
└── Column (scrollable)
    ├── MonthSelector (period navigation)
    ├── SafeToSpendCard (gradient remaining budget)
    ├── SpendingDonutCard (Canvas donut chart)
    └── RecentTransactionsCard (last 5 transactions)
```

**Key components:**
- **`PeriodSelector`** — Arrow buttons for period navigation + clickable date label opening `DatePickerDialog`. Horizontal swipe navigation (48px threshold) between periods.
- **`SafeToSpendCard`** — Gradient card with animated value. Green when positive (under budget), red when negative (over budget).
- **`SpendingDonutCard`** — Canvas-drawn donut chart with color-coded segments per category. Tap legend items to highlight categories.
- **`RecentTransactionsCard`** — Last 5 transactions with sparkle emoji (✨) indicator for AI-parsed entries.

---

### TransactionsScreen (`ui/screens/TransactionsScreen.kt`)

**Inputs:** `TransactionsViewModel` data via StateFlow

**Layout hierarchy:**
```
Scaffold
├── TopAppBar (title)
├── Column (scrollable)
│   ├── Search bar
│   ├── Category filter LazyRow
│   ├── Error section (rejected notifications)
│   └── Date-grouped transaction list
└── FAB (add transaction)
```

**Key components:**
- **Search bar** — Filters transactions by merchant name (case-insensitive)
- **Category filter chips** — Horizontal `LazyRow` of `AssistChip` components, toggles `TransactionsViewModel.selectedFilter`
- **Error section** — Shows rejected notifications with "Open" button navigating to `ResolveErrorScreen`
- **Date-grouped list** — Transactions grouped by date using `groupBy` + `LazyColumn`
- **`TransactionRow`** — Merchant, category, date, amount, and confidence progress bar (color-coded: green ≥0.9, amber ≥0.75, red <0.75)
- **`RejectedItemRow`** — Title, text, error reason, timestamp, and "Open" link
- **`AddTransactionBottomSheet`** — Modal bottom sheet for manual entry (merchant, amount, category dropdown)
- **`EditTransactionBottomSheet`** — Modal for editing existing transactions with delete option
- **Delete with undo** — Snackbar with "Undo" action calls `restoreTransaction()`

---

### BudgetsScreen (`ui/screens/BudgetsScreen.kt`)

**Inputs:** `BudgetsViewModel` data via StateFlow

**Layout hierarchy:**
```
Scaffold
├── TopAppBar (title + period navigation)
├── Column (scrollable)
│   ├── Over-budget warning banner (if applicable)
│   └── Budget cards list
└── FAB (add category)
```

**Key components:**
- **`BudgetCard`** — Category card with animated progress bar. Color transitions: green (<60% spent) → yellow (60–85%) → red (≥85%). Shows spent amount vs. limit.
- **`BudgetEditBottomSheet`** — Modal bottom sheet with:
  - Scrubbing slider for budget limit (auto-expands max when typing higher values)
  - Manual amount input field (syncs bidirectionally with slider)
  - Label and emoji editing
  - Delete confirmation dialog (reassigns transactions to UNCATEGORIZED)
- **`AddCustomCategoryDialog`** — Dialog for creating new budget categories with label, emoji, and limit
- **Over-budget warning card** — Tappable banner that scrolls to the offending category

---

### SettingsScreen (`ui/screens/SettingsScreen.kt`)

**Inputs:** `SettingsViewModel` data via StateFlow

**Layout hierarchy:**
```
Scaffold
└── Column (scrollable)
    ├── Permissions card
    ├── Process immediately toggle
    ├── Budget Period section
    │   ├── Radio buttons for period type
    │   └── Conditional controls (day-of-week chips / anchor date picker)
    ├── Ignore apps (navigates to IgnoreAppsScreen)
    ├── Manage Rules (navigates to ManageRulesScreen)
    ├── Model Status card
    ├── Debug section (DEBUG builds only)
    ├── Stats row
    ├── Process Now button + progress indicator
    ├── Export to CSV
    └── Wipe All Data
```

**Key components:**
- **Permissions card** — Shows status of Notification Listener and Post Notifications with grant buttons
- **Process immediately toggle** — `processImmediately` setting from `SettingsViewModel`
- **Budget Period controls** — Radio buttons for Monthly / SemiMonthly / Weekly / Biweekly. Weekly shows day-of-week chips; Biweekly shows anchor date picker.
- **Model Status** — Indicator with progress bar showing model installation status
- **Test Notification Generator** (DEBUG only) — Title/text input fields + "Post Test Notification" button for testing the notification listener pipeline
- **Stats row** — Transaction count and pending notification count
- **Process Now button** — Triggers `SettingsViewModel.processNow()` with progress indicator
- **Export to CSV** — Calls `SettingsViewModel.exportCsv()` → shares CSV via system share sheet
- **Wipe All Data** — Confirmation dialog → calls `SettingsViewModel.wipeAll()`

---

### ManageRulesScreen (`ui/screens/ManageRulesScreen.kt`)

**Inputs:** `SettingsViewModel` data via StateFlow

**Layout hierarchy:**
```
Scaffold
├── TopAppBar (title)
├── Search bar
├── Rule cards list
└── FAB (add rule)
```

**Key components:**
- **Search bar** — Filters rules by display label
- **Rule cards** — Shows `displayLabel()` and match details. Edit and delete buttons per rule.
- **`AddRuleSheet`** — Modal bottom sheet with:
  - `ChipGroup` for Match Field (Merchant / Notification text)
  - `ChipGroup` for Action (Set Category / Set Merchant / Ignore)
  - Query text input
  - Category selection (chip group) or forced merchant text input depending on action
  - Save/Cancel buttons

---

### OnboardingScreens (`ui/screens/OnboardingScreens.kt`)

**`OnboardingFlowScreen`** — 3-step wizard managed by local `mutableStateOf(0..2)`:

1. **Welcome** (`step 0`) — "Your money. Your device. No cloud." with feature bullets. "Get Started" → step 1.
2. **Permissions** (`step 1`) — Grants Notification Listener + Post Notifications. Live status polling every 1 second. "Next" → step 2 (requires both permissions granted).
3. **Model** (`step 2`) — File picker for `.literlm` model file. Progress indicator. Auto-advances when `modelStatus.isDownloaded` becomes true.

**Helper composables:**
- `OnboardingWelcomeScreen`
- `OnboardingPermissionScreen` with `PermissionStatusRow`
- `OnboardingModelScreen`
- `isPostNotificationsGranted(context)` — checks Android 13+ permission
- `isNotificationListenerEnabled(context)` — parses `Settings.Secure.enabled_notification_listeners`

---

### ResolveErrorScreen (`ui/screens/ResolveErrorScreen.kt`)

**Role:** Full-page screen for resolving rejected notifications.

**Layout:**
```
Scaffold
└── Column
    ├── TopAppBar (back button + "Resolve Error")
    ├── Scrollable content
    │   ├── Notification details card
    │   ├── Error reason card (errorContainer color)
    │   ├── Merchant name input
    │   ├── Amount input (decimal keyboard)
    │   └── Category chip selection
    └── Bottom action bar
        ├── Delete Error (left)
        └── Cancel / Save to Database (right)
```

**Validation:** Merchant must be non-blank, amount must be positive (>0.0) before "Save to Database" is enabled.

---

### EmptyScreen (`ui/screens/EmptyScreen.kt`)

**`EmptyState(emoji, title, message)`** — Reusable empty state composable:
- Centered large emoji (displayMedium)
- Title (titleMedium)
- Descriptive message (bodyMedium, onSurfaceVariant, center-aligned)
- Used by TransactionsScreen and other screens for empty lists

---

## Navigation

### AppDestination (`ui/navigation/AppDestination.kt`)

Sealed class defining all navigation routes:

| Destination | Route | Label | Icon | Bottom Nav |
|---|---|---|---|---|
| OnboardingWelcome | `onboarding_welcome` | Welcome | Home | Yes |
| OnboardingPermission | `onboarding_permission` | Permissions | Settings | Yes |
| OnboardingModel | `onboarding_model` | Model | Settings | Yes |
| Dashboard | `dashboard` | Dashboard | Home | Yes |
| Transactions | `transactions` | Transactions | List | Yes |
| Budgets | `budgets` | Budgets | AccountCircle | Yes |
| Settings | `settings` | Settings | Settings | Yes |
| Lab | `lab` | LLM Lab | Settings | No |
| ManageRules | `manage_rules` | Manage Rules | Settings | No |
| ResolveError | `resolve_error/{errorId}` | Resolve Error | Settings | No |

### MainActivity Navigation Setup

```kotlin
// Onboarding check
if (!onboardingCompleted) {
    // Show OnboardingFlowScreen instead of main nav shell
}

// Main navigation
NavHost(navController, startDestination = AppDestination.Dashboard.route) {
    composable(AppDestination.Dashboard.route) { DashboardScreen(...) }
    composable(AppDestination.Transactions.route) { TransactionsScreen(...) }
    composable(AppDestination.Budgets.route) { BudgetsScreen(...) }
    composable(AppDestination.Settings.route) { SettingsScreen(...) }
    composable(AppDestination.ManageRules.route) { ManageRulesScreen(...) }
    composable(AppDestination.ResolveError.routeWithArgs) {
        ResolveErrorScreen(
            error = ...,
            onBack = navController::popBackStack,
            ...
        )
    }
}

// Bottom navigation
BottomNavigation {
    AppDestination.bottomDestinations.forEach { destination ->
        // Selected state + click handler
    }
}
```

---

## Theme

### Color (`ui/theme/Color.kt`)

Material 3 color tokens:
- **Dark:** Purple80, PurpleGrey80, Pink80
- **Light:** Purple40, PurpleGrey40, Pink40

### Theme (`ui/theme/Theme.kt`)

```kotlin
@Composable
fun NemeBudgetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
```

- Supports dark mode (system-driven)
- Dynamic colors on Android 12+ (API 31+)
- Falls back to static color schemes on older devices

### Typography (`ui/theme/Type.kt`)

Minimal typography setup:
- Only `bodyLarge` explicitly defined (16sp, Default font family)
- Other styles use Material 3 defaults

---

## UI Patterns

### StateFlow + collectAsStateWithLifecycle

All ViewModels expose data via `StateFlow`. Screens use:
```kotlin
val data by viewModel.data.collectAsStateWithLifecycle()
```

This ensures:
- Lifecycle-aware collection (stops when screen is destroyed)
- Automatic recomposition on value changes
- No memory leaks

### Bottom Sheet Modal Pattern

Used in TransactionsScreen, BudgetsScreen, ManageRulesScreen:
```kotlin
ModalBottomSheet(
    onDismissRequest = { showSheet = false },
    sheetState = rememberModalBottomSheetState()
) {
    // Sheet content
}
```

### Chip Group (`ManageRulesScreen.kt`)

Generic `ChipGroup<T>` composable for horizontal chip selection:
```kotlin
@Composable
fun <T> ChipGroup(
    options: List<T>,
    selectedItem: T?,
    onItemSelected: (T) -> Unit,
    label: @Composable (T) -> String
)
```

### Confidence Progress Bar

Used in `TransactionRow`:
```kotlin
LinearProgressIndicator(
    progress = { transaction.confidence },
    color = when {
        confidence >= 0.9f -> Color.Green
        confidence >= 0.75f -> Color.Yellow
        else -> Color.Red
    }
)
```

### Swipe Navigation

DashboardScreen implements horizontal swipe for period navigation:
```kotlin
val swipeThreshold = 48.dp
Box(modifier = Modifier.pointerInput(Unit) {
    swipeHorizontal(swipeThreshold) { offset ->
        if (offset > swipeThreshold) nextPeriod()
        else if (offset < -swipeThreshold) previousPeriod()
    }
})
```
