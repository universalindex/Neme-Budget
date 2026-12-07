package com.example.nemebudget.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.nemebudget.model.CategoryDefinition
import com.example.nemebudget.model.Transaction
import com.example.nemebudget.repository.AppRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine

class DashboardViewModel(private val repo: AppRepository, private val navigator: PeriodNavigator) : ViewModel() {

    // Tracks "which period, relative to right now" the user has navigated to.
    // Recomputed whenever periodConfig changes (e.g. user switches Weekly -> Monthly in settings).

    val isCurrentPeriod = navigator.isCurrentPeriod

    fun jumpToPresent() = navigator.jumpToPresent()
    val currentPeriod = navigator.currentPeriod
        @OptIn(ExperimentalCoroutinesApi::class)
    val transactions: StateFlow<List<Transaction>> = currentPeriod
        .flatMapLatest { period -> repo.getTransactionsByDateRange(period.startMillis, period.endMillis) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val spendingByCategory: StateFlow<Map<CategoryDefinition, Double>> = transactions
        .map { list -> list.groupBy { it.category }.mapValues { (_, txns) -> txns.sumOf { it.amount } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val safeToSpend: StateFlow<Double> = combine(
        transactions,
        repo.getBudgets()
    ){ txList, budgetList ->
        budgetList.sumOf { it.limit } - txList.sumOf { it.amount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0.0)
    val totalBudget: StateFlow<Double> = repo.getBudgets()
        .map { list -> list.sumOf { it.limit } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0.0)
    fun previousPeriod() {
        navigator.previous()
    }

    fun nextPeriod() {
        navigator.next()
    }

    fun jumpToDate(millis: Long) {
        navigator.jumpToDate(millis)
    }
}


