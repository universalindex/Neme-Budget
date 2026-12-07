package com.example.nemebudget
import android.app.Application
import com.example.nemebudget.db.AppDatabase
import com.example.nemebudget.llm.LlmPipeline
import com.example.nemebudget.repository.AppRepository
import com.example.nemebudget.repository.RealRepository
import com.example.nemebudget.viewmodel.PeriodNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class NemeApp : Application() {
    val pipeline: LlmPipeline by lazy { LlmPipeline(this) }

    val repository: AppRepository by lazy {
        RealRepository(this, AppDatabase.getDatabase(this), pipeline)
    }
    val dashboardNavigator: PeriodNavigator by lazy {
        PeriodNavigator(repository, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
    val budgetsNavigator: PeriodNavigator by lazy {
        PeriodNavigator(repository, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
}