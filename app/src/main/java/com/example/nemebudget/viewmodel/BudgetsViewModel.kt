package com.example.nemebudget.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.nemebudget.model.Budget
import com.example.nemebudget.model.Transaction
import com.example.nemebudget.repository.AppRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine

class BudgetsViewModel(private val repo: AppRepository, private val navigator: PeriodNavigator) : ViewModel() {
    val currentPeriod = navigator.currentPeriod
    val isCurrentPeriod = navigator.isCurrentPeriod
    @OptIn(ExperimentalCoroutinesApi::class)
    val periodTransactions: StateFlow<List<Transaction>> = currentPeriod
        .flatMapLatest { period ->
            repo.getTransactionsByDateRange(period.startMillis, period.endMillis)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val budgets: StateFlow<List<Budget>> =
        combine(repo.getBudgets(), periodTransactions) { budgetList, txns ->

            // PART A (example, same idea as your spendingByCategory):
            val totals = txns
                .groupBy { it.category.id }
                .mapValues { (_, list) -> list.sumOf { it.amount } }

            // PART B (yours to write):
            budgetList.map { budget ->
                budget.copy(spent = totals[budget.id] ?: 0.0)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun upsertBudget(budget: Budget) {
        viewModelScope.launch {
            repo.upsertBudget(budget)
        }
    }

    fun addCustomCategory(label: String, emoji: String, limit: Double) {
        viewModelScope.launch {
            repo.addCustomBudgetCategory(label, emoji, limit)
        }
    }

    fun updateBudgetCategoryMeta(budgetId: String, label: String, emoji: String) {
        viewModelScope.launch {
            repo.updateBudgetCategoryMeta(budgetId, label, emoji)
        }
    }

    fun softDeleteBudgetCategory(budgetId: String) {
        viewModelScope.launch {
            repo.softDeleteBudgetCategory(budgetId)
        }
    }

    fun previousPeriod() = navigator.previous()
    fun nextPeriod() = navigator.next()
    fun jumpToDate(millis: Long) = navigator.jumpToDate(millis)
    fun jumpToPresent() = navigator.jumpToPresent()

}

