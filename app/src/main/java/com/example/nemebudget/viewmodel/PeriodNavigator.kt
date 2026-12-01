package com.example.nemebudget.viewmodel

import com.example.nemebudget.model.AppSettings
import com.example.nemebudget.repository.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn



class PeriodNavigator(repo: AppRepository, scope: CoroutineScope) {
    private val settings = repo.getSettings()
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    private val _referenceMillis = MutableStateFlow(System.currentTimeMillis())

    val currentPeriod: StateFlow<BudgetPeriod> =
        combine(settings, _referenceMillis) { s, ref -> periodContaining(s.periodConfig, ref) }
            .stateIn(scope, SharingStarted.Eagerly,
                periodContaining(BudgetPeriodConfig.Monthly, System.currentTimeMillis()))

    val isCurrentPeriod: StateFlow<Boolean> = currentPeriod
        .map { System.currentTimeMillis() in it.startMillis..it.endMillis }
        .stateIn(scope, SharingStarted.Eagerly, true)

    fun previous() { _referenceMillis.value = currentPeriod.value.previous().startMillis }
    fun next() { _referenceMillis.value = currentPeriod.value.next().startMillis }
    fun jumpToDate(millis: Long) { _referenceMillis.value = millis }
    fun jumpToPresent() { _referenceMillis.value = System.currentTimeMillis() }
}