package com.example.nemebudget.ui.screens

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.example.nemebudget.viewmodel.BudgetPeriodConfig
import android.app.DatePickerDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.nemebudget.BuildConfig
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nemebudget.model.ProcessingState
import com.example.nemebudget.viewmodel.SettingsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import androidx.compose.material3.RadioButton
import java.util.Locale
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.nemebudget.R
import com.example.nemebudget.llm.LlmProcessingService
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class DeviceAppItem(
    val label: String,
    val packageName: String
)
@Composable
private fun PeriodTypeRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun DayOfWeekChipRow(
    selectedDay: Int,
    onDaySelected: (Int) -> Unit
) {
    val days = listOf(
        Calendar.SUNDAY to "Sun",
        Calendar.MONDAY to "Mon",
        Calendar.TUESDAY to "Tue",
        Calendar.WEDNESDAY to "Wed",
        Calendar.THURSDAY to "Thu",
        Calendar.FRIDAY to "Fri",
        Calendar.SATURDAY to "Sat"
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        days.forEach { [day, label] ->
            FilterChip(                       // use whichever chip type your old code used
                selected = selectedDay == day,
                onClick = { onDaySelected(day) },
                label = { Text(label) }
            )
        }
    }
}
@Composable
private fun AnchorDateButton(anchorMillis: Long, onAnchorPicked: (Long) -> Unit) {
    val context = LocalContext.current
    val cal = Calendar.getInstance().apply { timeInMillis = anchorMillis }
    Text("Period start date:")
    Text("Budget will refresh every 14 days after this date", style = MaterialTheme.typography.bodySmall)
    Button(
        onClick = {
            DatePickerDialog(
                context,
                { _, year, month, dayOfMonth ->
                    cal.set(year, month, dayOfMonth, 0, 0, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    onAnchorPicked(cal.timeInMillis)
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH
                )
            ).show()
        },
    ) {
        Text(SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(anchorMillis)))
    }
}
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpenManageRules: () -> Unit, onOpenLicenses: () -> Unit,) {
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Notification permission is required for test alerts.", Toast.LENGTH_SHORT).show()
        }
    }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingNotificationCount.collectAsStateWithLifecycle()
    val processingState by viewModel.processingState.collectAsStateWithLifecycle()
    var showWipeDialog by remember { mutableStateOf(false) }
    var showIgnoreAppsSubmenu by remember { mutableStateOf(false) }
    var testNotificationTitle by remember { mutableStateOf("America First Alert") }
    var testNotificationText by remember {
        mutableStateOf("Card Guard Credit Card *3320 $9.13 at SQ *KIWI LOCO FROZEN Y. Tap for details.")
    }
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.US) }
    var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var postNotificationsGranted by remember { mutableStateOf(isPostNotificationsGranted(context)) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        listenerEnabled = isNotificationListenerEnabled(context)
        postNotificationsGranted = isPostNotificationsGranted(context)
    }

    if (showIgnoreAppsSubmenu) {
        IgnoreAppsScreen(
            viewModel = viewModel,
            onBack = { showIgnoreAppsSubmenu = false }
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }
        if (!listenerEnabled || !postNotificationsGranted)
            item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Required Permissions", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Status: Listener ${if (listenerEnabled) "Granted" else "Missing"} | Notifications ${if (postNotificationsGranted) "Granted" else "Missing"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "For automatic bank scanning after install, grant both permissions once.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    if (!listenerEnabled) {
                        Button(
                            onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant Notification Listener")
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !postNotificationsGranted) {
                        Button(
                            onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant Post Notifications")
                        }
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Process immediately", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Parse each alert as it arrives instead of in batches. Uses more battery.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = settings.processImmediately,
                        onCheckedChange = viewModel::setProcessNow
                    )
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Budget Period", style = MaterialTheme.typography.titleMedium)

                    PeriodTypeRow(
                        label = "Monthly",
                        selected = settings.periodConfig is BudgetPeriodConfig.Monthly,
                        onClick = { viewModel.updatePeriodConfig(BudgetPeriodConfig.Monthly) }
                    )
                    PeriodTypeRow(
                        label = "1st & 15th",
                        selected = settings.periodConfig is BudgetPeriodConfig.SemiMonthly,
                        onClick = { viewModel.updatePeriodConfig(BudgetPeriodConfig.SemiMonthly) }
                    )
                    PeriodTypeRow(
                        label = "Weekly",
                        selected = settings.periodConfig is BudgetPeriodConfig.Weekly,
                        onClick = {
                            // Default to Sunday the first time Weekly is picked.
                            viewModel.updatePeriodConfig(BudgetPeriodConfig.Weekly(Calendar.SUNDAY))
                        }
                    )
                    if (settings.periodConfig is BudgetPeriodConfig.Weekly) {
                        val current = settings.periodConfig as BudgetPeriodConfig.Weekly
                        Text("Week start day")
                        DayOfWeekChipRow(
                            selectedDay = current.startDayOfWeek,
                            onDaySelected = { day -> viewModel.updatePeriodConfig(BudgetPeriodConfig.Weekly(day)) }
                        )
                    }

                    PeriodTypeRow(
                        label = "Biweekly",
                        selected = settings.periodConfig is BudgetPeriodConfig.Biweekly,
                        onClick = {
                            // Default anchor to today the first time Biweekly is picked.
                            viewModel.updatePeriodConfig(BudgetPeriodConfig.Biweekly(System.currentTimeMillis()))
                        }
                    )
                    if (settings.periodConfig is BudgetPeriodConfig.Biweekly) {
                        val current = settings.periodConfig as BudgetPeriodConfig.Biweekly
                        AnchorDateButton(
                            anchorMillis = current.anchorMillis,
                            onAnchorPicked = { millis -> viewModel.updatePeriodConfig(BudgetPeriodConfig.Biweekly(millis)) }
                        )
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showIgnoreAppsSubmenu = true }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Ignore apps", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${settings.ignoredApps.size} selected",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open ignore apps")
                }
            }
        }

        item {
            Text(
                "Select apps here to prevent their notifications from ever being processed.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenManageRules() }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Manage Rules", style = MaterialTheme.typography.titleMedium)
                        Text("Open the rule list, search, add, or remove saved rules.", style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Manage rules")
                }
            }
        }

        item {
            Text(
                "Rules allow you to create hardcoded shortcuts to override LLM behavior For example you can make a rule that every time a notification has the text McD it automatically" +
                        " has the merchant McDonalds.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (BuildConfig.DEBUG) {
        item { HorizontalDivider() }

        item {
            Text("🧪 Test Notification Generator", style = MaterialTheme.typography.titleMedium)
        }

        item {
            Text(
                "Post a test bank notification to debug the encryption pipeline. It will be intercepted and saved to the encrypted database.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        item {
            OutlinedTextField(
                value = testNotificationTitle,
                onValueChange = { testNotificationTitle = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Notification title") },
                placeholder = { Text("Card Guard") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
            )
        }

        item {
            OutlinedTextField(
                value = testNotificationText,
                onValueChange = { testNotificationText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Notification text") },
                placeholder = { Text("You spent $45.99 at Starbucks") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
        }

        item {
            Button(
                onClick = {
                    postTestNotification(
                        context = context,
                        notificationTitle = testNotificationTitle,
                        notificationText = testNotificationText
                    )
                },
                enabled = testNotificationText.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Post Test Notification")
            }
        }}
        item { HorizontalDivider() }

        item {
            Text("Transactions stored locally: $totalCount")
            Text("Queued notifications: $pendingCount")
        }
        item {
            val isRunning = processingState is ProcessingState.Processing
            val buttonLabel = when (val state = processingState) {
                is ProcessingState.Processing -> "Processing ${state.processedCount}/${state.totalCount}"
                else -> "Process Now"
            }
            Button(onClick = { viewModel.processImmediately { limit -> LlmProcessingService.start(context) } }) {
                Text(buttonLabel)
            }
        }


        item {
            when (val state = processingState) {
                is ProcessingState.Processing -> {
                    val progress = if (state.totalCount <= 0) 0f else state.processedCount.toFloat() / state.totalCount.toFloat()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Processing ${state.processedCount} of ${state.totalCount}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        state.currentItemLabel?.takeIf { it.isNotBlank() }?.let { current ->
                            Text(
                                text = "Current: $current",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                is ProcessingState.Success -> {
                    Text(
                        "Last processed ${timeFormatter.format(Date(state.completedAtMillis))}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                is ProcessingState.Error -> {
                    Text(
                        "Processing failed: ${state.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                ProcessingState.Idle -> Unit
            }
        }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showWipeDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text("Wipe All Data")
                    }
                        Button(onClick = {
                            viewModel.exportCsv { csvString ->
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) {
                                        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val file = File(dir, "transactions.csv")
                                        file.writeText(csvString)
                                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    }
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Export transactions"))
                                }
                            }
                        }) { Text("Export to CSV") }

                }
            }
            item {
                ListItem(
                    modifier = Modifier.clickable(onClick = onOpenLicenses),
                    trailingContent = {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                                    },
                    supportingContent = { Text("Libraries and credits used in this app") },
                    content = { Text("Open source licenses") },
                )
            }
            item {
                val annotatedString = buildAnnotatedString {
                    append("Click ")

                    withLink(
                        LinkAnnotation.Url(
                            url = "https://universalindex.github.io/Neme-Budget/PRIVACY",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = Color(0xFF1A73E8),
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append("Privacy Policy")
                    }


                }

                Text(text = annotatedString)
            }
        }


    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            title = { Text("Wipe all local data?") },
            text = { Text("This deletes all transactions, budgets, and settings on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.wipeAll()
                    showWipeDialog = false
                }) {
                    Text("Wipe")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun LicensesScreen() {
    val libraries by produceLibraries(R.raw.aboutlibraries)
    LibrariesContainer(libraries, Modifier.fillMaxSize())
}
@Composable
private fun IgnoreAppsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var deviceApps by remember { mutableStateOf<List<DeviceAppItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }


    LaunchedEffect(context) {
        deviceApps = loadInstalledLaunchableApps(context.packageManager)
    }

    val combinedApps = remember(deviceApps, settings.ignoredApps, viewModel.knownSpamApps) {
        buildMap {
            viewModel.knownSpamApps.forEach { known ->
                put(known.packageName, DeviceAppItem(label = known.label, packageName = known.packageName))
            }
            deviceApps.forEach { app -> put(app.packageName, app) }
            settings.ignoredApps.forEach { pkg ->
                putIfAbsent(pkg, DeviceAppItem(label = pkg, packageName = pkg))
            }
        }.values
            .sortedWith(compareBy<DeviceAppItem> { it.label.lowercase(Locale.US) }.thenBy { it.packageName })
    }

    val filteredApps = remember(combinedApps, searchQuery) {
        val query = searchQuery.trim()
        if (query.isBlank()) combinedApps else {
            combinedApps.filter { app ->
                app.label.contains(query, ignoreCase = true) || app.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Ignore Apps", style = MaterialTheme.typography.headlineSmall)
            }
        }

        item {
            Text(
                "Choose any app to ignore. This is saved now and will be applied to notification ingest when the listener pipeline is connected.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search apps or package name") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        items(filteredApps) { app ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(app.label)
                    Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = app.packageName in settings.ignoredApps,
                    onCheckedChange = { ignored -> viewModel.setIgnoredApp(app.packageName, ignored) }
                )
            }
        }
    }
}

private fun loadInstalledLaunchableApps(packageManager: PackageManager): List<DeviceAppItem> {
    val intent = Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
    }

    return packageManager.queryIntentActivities(intent, 0)
        .map { info ->
            DeviceAppItem(
                label = info.loadLabel(packageManager).toString().ifBlank { info.activityInfo.packageName },
                packageName = info.activityInfo.packageName
            )
        }
        .distinctBy { it.packageName }
}

/**
 * Posts a test notification that mimics a bank transaction notification.
 * This is used for debugging the BankNotificationListenerService encryption pipeline.
 */
private fun postTestNotification(
    context: Context,
    notificationTitle: String,
    notificationText: String
) {
    if (!isPostNotificationsGranted(context)) {
        Toast.makeText(context, "Grant Post Notifications first.", Toast.LENGTH_SHORT).show()
        return
    }

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    // Create a notification channel for Android 8+
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
            "test_bank_channel",
            "Test Bank Notifications",
            NotificationManager.IMPORTANCE_HIGH
        )
        notificationManager.createNotificationChannel(channel)
    }

    val resolvedTitle = notificationTitle.ifBlank { "Card Guard" }

    val notification = NotificationCompat.Builder(context, "test_bank_channel")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(resolvedTitle)
        .setContentText(notificationText)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .build()

    // Post with a unique ID based on timestamp
    notificationManager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
}

private fun isPostNotificationsGranted(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false

    return enabledListeners.split(':').any { flattened ->
        val component = ComponentName.unflattenFromString(flattened)
        component?.packageName == context.packageName
    }
}
