package dev.textterminal.launcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.textterminal.core.AppEntry
import dev.textterminal.core.AppFilter
import dev.textterminal.core.AppSorter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LauncherViewModel(
    private val source: AppSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val allApps = MutableStateFlow<List<AppEntry>>(emptyList())
    val query = MutableStateFlow("")

    val visibleApps: StateFlow<List<AppEntry>> =
        combine(allApps, query) { apps, q -> AppFilter.filter(apps, q) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val unwatch = source.watch { refresh() }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            allApps.value = withContext(io) { AppSorter.sort(source.load()) }
        }
    }

    fun launch(app: AppEntry) {
        source.launch(app)
        query.value = ""
    }

    override fun onCleared() {
        unwatch()
    }
}
