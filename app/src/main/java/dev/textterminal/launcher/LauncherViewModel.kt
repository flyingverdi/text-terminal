package dev.textterminal.launcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.textterminal.core.AppEntry
import dev.textterminal.core.AppFilter
import dev.textterminal.core.AppSorter
import dev.textterminal.core.CommandParser
import dev.textterminal.core.CommandRunner
import dev.textterminal.core.OutputLine
import dev.textterminal.core.Stopwatch
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LauncherViewModel(
    private val source: AppSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Monotonic milliseconds; Android's elapsedRealtime keeps counting in deep sleep. */
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : ViewModel() {
    private val allApps = MutableStateFlow<List<AppEntry>>(emptyList())
    private val runner = CommandRunner(source, clock).apply { stopwatch = source.loadStopwatch() }

    private val _stopwatch = MutableStateFlow(runner.stopwatch)

    /** Shown under the clock while it is running or has time on it. */
    val stopwatch: StateFlow<Stopwatch> = _stopwatch.asStateFlow()

    fun now(): Long = clock()

    val query = MutableStateFlow("")

    private val _output = MutableStateFlow<List<OutputLine>>(emptyList())

    /** Lines printed above the prompt, newest last. */
    val output: StateFlow<List<OutputLine>> = _output.asStateFlow()

    val visibleApps: StateFlow<List<AppEntry>> =
        combine(allApps, query) { apps, q -> AppFilter.filter(apps, CommandParser.filterText(q)) }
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

    /** Enter at the prompt. */
    fun submit() {
        show(runner.run(query.value, allApps.value))
        query.value = ""
    }

    /** A tap on an app row; runs a typed command such as `rm ` on that app. */
    fun tap(app: AppEntry) {
        show(runner.runOnTap(query.value, app))
        query.value = ""
    }

    /** Home pressed while already home: start fresh. */
    fun reset() {
        query.value = ""
        _output.value = emptyList()
    }

    private fun show(result: CommandRunner.Result) {
        if (runner.stopwatch != _stopwatch.value) {
            _stopwatch.value = runner.stopwatch
            source.saveStopwatch(runner.stopwatch)
        }
        val base = if (result.clear) emptyList() else _output.value
        _output.value = (base + result.lines).takeLast(MAX_OUTPUT_LINES)
    }

    override fun onCleared() {
        unwatch()
    }

    companion object {
        /** Enough for the help text plus its echo line. */
        const val MAX_OUTPUT_LINES = 17
    }
}
