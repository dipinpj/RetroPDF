package org.example.project

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel

internal class BillingViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: BillingRepository = PlayBillingRepository(application)
    val state = repository.state

    fun refresh() = repository.refresh()

    fun restore() = repository.refresh(restore = true)

    fun buy(activity: ComponentActivity) = repository.buy(activity)

    override fun onCleared() = repository.close()
}
