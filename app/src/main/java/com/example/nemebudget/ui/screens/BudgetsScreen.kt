package com.example.nemebudget.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nemebudget.model.Budget
import com.example.nemebudget.model.Transaction
import com.example.nemebudget.viewmodel.BudgetsViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import com.example.nemebudget.ui.components.PeriodSelector
import com.example.nemebudget.ui.components.TransactionRow
import com.example.nemebudget.ui.components.periodSwipe
import java.text.SimpleDateFormat
import java.util.Date

private const val CATEGORY_LABEL_MAX_LENGTH = 50
private val CATEGORY_LABEL_ALLOWED = Regex("""^[A-Za-z0-9 !@#$%^&*()_+\-:;.,/?]*$""")

@Composable
fun BudgetsScreen(viewModel: BudgetsViewModel) {
    val budgets by viewModel.budgets.collectAsStateWithLifecycle()
    val overBudget = budgets.filter { it.limit > 0 && it.spent > it.limit }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentPeriod by viewModel.currentPeriod.collectAsStateWithLifecycle()
    val isCurrent by viewModel.isCurrentPeriod.collectAsStateWithLifecycle()
    val onPrevious = viewModel::previousPeriod
    val onNext = viewModel::nextPeriod
    var editingBudget by remember { mutableStateOf<Budget?>(null) }
    var showingAddCustomDialog by remember { mutableStateOf(false) }
    val periodTransactions by viewModel.periodTransactions.collectAsStateWithLifecycle()
    var viewingTransactionsFor by remember { mutableStateOf<Budget?>(null) }
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .periodSwipe(onPrevious, onNext)
        ,
        contentWindowInsets = WindowInsets(5.dp, 5.dp ),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showingAddCustomDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add custom budget")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Budgets", style = MaterialTheme.typography.headlineSmall)
            }
            item {
                PeriodSelector(
                    label = currentPeriod.label(),
                    startMillis = currentPeriod.startMillis,
                    isCurrent = isCurrent,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onJumpToDate = viewModel::jumpToDate,
                    onJumpToPresent = viewModel::jumpToPresent
                )
            }
            if (budgets.isEmpty()) {
                item {
                    EmptyState(
                        emoji = "💰",
                        title = "No budgets yet",
                        message = "Tap the + to add your first budget.",
                        modifier = Modifier.padding(top = 48.dp)
                    )
                }
            }
            item {
                AnimatedVisibility(visible = overBudget.isNotEmpty()) {
                    val offender = overBudget.firstOrNull()
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = "Warning: ${offender?.label ?: "A budget"} is over it's spending limit!",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .clickable {
                                    val offenderId = offender?.id ?: return@clickable
                                    val budgetIndex = budgets.indexOfFirst { it.id == offenderId }
                                    if (budgetIndex >= 0) {
                                        scope.launch { listState.animateScrollToItem(budgetIndex + 3) }
                                    }
                                }
                                .padding(12.dp)
                        )
                    }
                }
            }

            items(budgets, key = { it.id }) { budget ->
                BudgetCard(
                    budget = budget,
                    modifier = Modifier.clickable { editingBudget = budget },
                    onViewTransactions = { viewingTransactionsFor = budget }
                )
            }
        }
    }

    editingBudget?.let { budget ->
        BudgetEditBottomSheet(
            budget = budget,
            onDismiss = { editingBudget = null },
            onSave = { updatedBudget, newLabel, newEmoji ->
                viewModel.upsertBudget(updatedBudget)
                if (newLabel != budget.label || newEmoji != budget.emoji) {
                    viewModel.updateBudgetCategoryMeta(budget.id, newLabel, newEmoji)
                }
                editingBudget = null
                scope.launch {
                    snackbarHostState.showSnackbar("Saved ${budget.label} budget")
                }
            },
            onDelete = { budgetToDelete ->
                viewModel.softDeleteBudgetCategory(budgetToDelete.id)
                editingBudget = null
                scope.launch {
                    snackbarHostState.showSnackbar("Deleted ${budgetToDelete.label}")
                }
            }
        )
    }
    viewingTransactionsFor?.let { budget ->
        val budgetTransactions = remember(periodTransactions, budget.id) {
            periodTransactions.filter { it.category.id == budget.id }
        }
        BudgetTransactionsSheet(
            budget = budget,
            periodLabel = currentPeriod.label(),
            transactions = budgetTransactions,
            onDismiss = { viewingTransactionsFor = null }
        )
    }

    if (showingAddCustomDialog) {
        AddCustomCategoryDialog(
            onDismiss = { showingAddCustomDialog = false },
            onCreate = { label, emoji, limit ->
                viewModel.addCustomCategory(label, emoji, limit)
                showingAddCustomDialog = false
                scope.launch {
                    snackbarHostState.showSnackbar("Added custom budget: $label")
                }
            }
        )
    }
}

@Composable
private fun BudgetCard(
    budget: Budget,
    modifier: Modifier = Modifier,
    onViewTransactions: () -> Unit
) {
    val safeLimit = budget.limit.coerceAtLeast(0.01)
    val progress = (budget.spent / safeLimit).toFloat().coerceIn(0f, 1f)
    val targetColor = when {
        progress < 0.60f -> Color(0xFF4CAF50)
        progress < 0.85f -> Color(0xFFFFC107)
        else -> Color(0xFFF44336)
    }
    val animatedColor by animateColorAsState(targetValue = targetColor, animationSpec = tween(600), label = "budget_color")
    val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(800), label = "budget_progress")

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${budget.emoji} ${budget.label}")
                Text("$${String.format(Locale.US, "%.2f", budget.spent)} / $${String.format(Locale.US, "%.2f", budget.limit)}")
            }
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                color = animatedColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tap to edit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onViewTransactions) {
                    Text("View transactions")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetEditBottomSheet(
    budget: Budget,
    onDismiss: () -> Unit,
    onSave: (updatedBudget: Budget, newLabel: String, newEmoji: String) -> Unit,
    onDelete: (budget: Budget) -> Unit
) {
    var showDeleteConfirm by remember(budget.id) { mutableStateOf(false) }
    var sliderMax by remember(budget.id) {
        mutableFloatStateOf(maxOf(100f, (budget.limit.toFloat() / 0.8f).coerceAtLeast(100f)))
    }
    var sliderValue by remember(budget.id) { mutableFloatStateOf(budget.limit.toFloat().coerceAtLeast(0f)) }
    var limitInput by remember(budget.id) { mutableStateOf(String.format(Locale.US, "%.2f", budget.limit)) }
    var labelInput by remember(budget.id) { mutableStateOf(budget.label) }
    var emojiInput by remember(budget.id) { mutableStateOf(budget.emoji) }
    val sliderState = rememberSliderState(
        value = if (sliderMax > 0f) (sliderValue / sliderMax).coerceIn(0f, 1f) else 0f,
        trackRange = 0f..1f
    )
    val parsedLimit = limitInput.toDoubleOrNull()
    val canSave = labelInput.trim().isNotBlank() && emojiInput.trim().isNotBlank() && parsedLimit != null && parsedLimit >= 0.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Edit Budget: ${budget.label}",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Actions: three equal-width buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) { Text("Cancel") }
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.weight(1f)
                ) { Text("Delete") }
                Button(
                    onClick = {
                        onSave(
                            budget.copy(limit = parsedLimit ?: budget.limit),
                            labelInput.trim(),
                            emojiInput.trim()
                        )
                    },
                    enabled = canSave,
                    modifier = Modifier.weight(1f)
                ) { Text("Save") }
            }

            // Slider with its current value above it
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Budget Limit", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "$${String.format(Locale.US, "%.2f", sliderValue)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    state = sliderState,
                    onValueChange = { fraction ->
                        sliderState.value = fraction
                        val actualValue = fraction * sliderMax
                        sliderValue = actualValue
                        limitInput = String.format(Locale.US, "%.2f", actualValue)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = limitInput,
                onValueChange = { next ->
                    limitInput = next
                    val typed = next.toDoubleOrNull() ?: return@OutlinedTextField
                    if (typed < 0.0) return@OutlinedTextField
                    val targetMax = maxOf(50f, (typed / 0.8).toFloat())
                    sliderMax = targetMax
                    sliderValue = typed.toFloat().coerceIn(0f, sliderMax)
                },
                label = { Text("Budget limit") },
                isError = parsedLimit == null || parsedLimit < 0.0,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            // Emoji and label share a row (1 : 3 split)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = emojiInput,
                    onValueChange = { emojiInput = it },
                    label = { Text("Icon") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { next ->
                        if (next.length <= CATEGORY_LABEL_MAX_LENGTH && CATEGORY_LABEL_ALLOWED.matches(next)) {
                            labelInput = next
                        }
                    },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.weight(3f)
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDeleteConfirm) {
        val destructiveTitle = "Delete budget?"
        val destructiveMessage = "This will delete '${budget.label}', it will remove any rules referencing it and designate all transactions that belong to it as 'Uncategorized'"

        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(destructiveTitle) },
            text = { Text(destructiveMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(budget)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AddCustomCategoryDialog(
    onDismiss: () -> Unit,
    onCreate: (label: String, emoji: String, limit: Double) -> Unit
) {
    var labelInput by remember { mutableStateOf("") }
    var emojiInput by remember { mutableStateOf("📁") }
    var limitInput by remember { mutableStateOf("100") }

    val parsedLimit = limitInput.toDoubleOrNull()
    val canCreate = labelInput.trim().isNotBlank() && emojiInput.trim().isNotBlank() && parsedLimit != null && parsedLimit > 0.0
    val labelHint =
        $$"Max $$CATEGORY_LABEL_MAX_LENGTH chars. Allowed: letters, numbers, spaces, and !@#$%^&*()_+-:;.,/?"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { next ->
                        if (next.length <= CATEGORY_LABEL_MAX_LENGTH && CATEGORY_LABEL_ALLOWED.matches(next)) {
                            labelInput = next
                        }
                    },
                    label = { Text("Budget label") },
                    supportingText = { Text(labelHint) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emojiInput,
                    onValueChange = { emojiInput = it },
                    label = { Text("Icon (emoji)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = limitInput,
                    onValueChange = { limitInput = it },
                    label = { Text("Initial limit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(labelInput.trim(), emojiInput.trim(), parsedLimit ?: 0.0) }, enabled = canCreate) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetTransactionsSheet(
    budget: Budget,
    periodLabel: String,
    transactions: List<Transaction>,
    onDismiss: () -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("MMM d", Locale.US) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("${budget.emoji} ${budget.label}", style = MaterialTheme.typography.titleLarge)
            Text(
                text = periodLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (transactions.isEmpty()) {
                Text(
                    "No transactions in this period.",
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(transactions, key = { it.id }) { txn ->
                        TransactionRow(
                            transaction = txn,
                            dateLabel = dateFormatter.format(Date(txn.date)),
                            onEdit = {}
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
