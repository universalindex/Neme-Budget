package com.example.nemebudget.ui.dashboard
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nemebudget.model.CategoryDefinition
import com.example.nemebudget.model.Transaction
import com.example.nemebudget.viewmodel.DashboardViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nemebudget.ui.components.PeriodSelector
import com.example.nemebudget.ui.components.periodSwipe
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onSeeAllTransactions: () -> Unit
) {
    val transactions by viewModel.transactions.collectAsStateWithLifecycle()
    val spendingByCategory by viewModel.spendingByCategory.collectAsStateWithLifecycle()
    val safeToSpend by viewModel.safeToSpend.collectAsStateWithLifecycle()
    val currentPeriod by viewModel.currentPeriod.collectAsStateWithLifecycle()
    val isCurrent by viewModel.isCurrentPeriod.collectAsStateWithLifecycle()
    val onPrevious = viewModel::previousPeriod
    val onNext = viewModel::nextPeriod
    val totalBudget by viewModel.totalBudget.collectAsStateWithLifecycle()


    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .periodSwipe(onPrevious, onNext),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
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

        item {
            SpendingDonutCard(spendingByCategory = spendingByCategory, totalBudget = totalBudget, safeToSpend = safeToSpend)
        }

        item {
            RecentTransactionsCard(
                transactions = transactions.take(5),
                onSeeAllTransactions = onSeeAllTransactions
            )
        }
    }
}

@Composable
private fun SpendingDonutCard(spendingByCategory: Map<CategoryDefinition, Double>, totalBudget: Double, safeToSpend: Double) {
    val entries = spendingByCategory.entries
        .filter { it.value > 0.0 }
        .sortedByDescending { it.value }
    val totalSpent = entries.sumOf { it.value }.toFloat()
    val overBudget = totalBudget > 0 && totalSpent > totalBudget.toFloat()
    var selectedIndex by remember { mutableIntStateOf(0) }
    if (selectedIndex > entries.lastIndex) selectedIndex = 0

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (overBudget) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Spending by Category", style = MaterialTheme.typography.titleMedium)

            if (entries.isEmpty()) {
                Text("No spending in this month yet.", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }


            val denominator = maxOf(totalBudget.toFloat(), totalSpent).coerceAtLeast(1f)
            val colors = listOf(
                Color(0xFF4FC3F7), Color(0xFF81C784), Color(0xFFFFB74D), Color(0xFFE57373),
                Color(0xFFBA68C8), Color(0xFFA1887F), Color(0xFF90A4AE), Color(0xFFFFD54F)
            )

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(220.dp)) {
                    // 1. the full "unused" ring, drawn first
                    drawArc(
                        color = Color.Black,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = 36f, cap = StrokeCap.Butt),
                        size = Size(size.width, size.height)
                    )

                    // 2. colored slices on top (your existing loop, but dividing by denominator)
                    var startAngle = -90f
                    entries.forEachIndexed { index, entry ->
                        val sweep = (entry.value.toFloat() / denominator) * 360f
                        drawArc(
                            color = colors[index % colors.size],
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = Stroke(width = 36f, cap = StrokeCap.Butt),
                            size = Size(size.width, size.height)
                        )
                        startAngle += sweep
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (safeToSpend >= 0) {
                        Text(
                            "Safe to Spend",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$${String.format(Locale.US, "%,.2f", safeToSpend)}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    else {
                        Text(
                            "Overbudget",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "$${String.format(Locale.US, "%,.2f", abs(safeToSpend))}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            entries.forEachIndexed { index, entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedIndex = index },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = colors[index % colors.size],
                            modifier = Modifier.size(10.dp),
                            shape = MaterialTheme.shapes.small
                        ) {}
                        Spacer(Modifier.size(8.dp))
                        Text("${entry.key.emoji} ${entry.key.label}")
                    }
                    Text("$${String.format(Locale.US, "%.2f", entry.value)}")
                }
            }
        }
    }
}

@Composable
private fun RecentTransactionsCard(
    transactions: List<Transaction>,
    onSeeAllTransactions: () -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("MMM d", Locale.US) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Activity", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "See All",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onSeeAllTransactions)
                )
            }

            if (transactions.isEmpty()) {
                Text("No transactions yet.")
            } else {
                transactions.forEach { txn ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${txn.category.emoji} ${txn.merchant}", fontWeight = FontWeight.Medium)
                            Text(dateFormatter.format(Date(txn.date)), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("-$${String.format(Locale.US, "%.2f", txn.amount)}")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
