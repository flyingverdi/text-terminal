package dev.textterminal.launcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.textterminal.core.AppEntry
import dev.textterminal.core.AppFilter
import dev.textterminal.core.AppSorter
import dev.textterminal.core.CommandParser
import dev.textterminal.core.CommandRunner
import dev.textterminal.core.CrashReport
import dev.textterminal.core.GameLaunch
import dev.textterminal.core.HackLine
import dev.textterminal.core.IrRemote
import dev.textterminal.core.SymaChannel
import dev.textterminal.core.SymaFrame
import dev.textterminal.core.OutputLine
import dev.textterminal.core.OutputLinger
import dev.textterminal.core.LauncherActions
import dev.textterminal.core.Stopwatch
import dev.textterminal.core.TermuxGame
import dev.textterminal.core.Weather
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LauncherViewModel(
    private val source: AppSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Monotonic milliseconds; Android's elapsedRealtime keeps counting in deep sleep. */
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    /** Null turns the weather lines off. */
    private val weatherSource: WeatherSource? = null,
    private val wallClock: () -> LocalDateTime = { LocalDateTime.now() },
    /** How long a command's lines stay above the prompt before they clear themselves. */
    private val lingerMs: (List<OutputLine>) -> Long = OutputLinger::ms,
) : ViewModel() {
    private val allApps = MutableStateFlow<List<AppEntry>>(emptyList())

    /** Weather shown under the clock. [problem] is a short line such as "weather: offline". */
    data class WeatherUi(val weather: Weather? = null, val problem: String? = null, val enabled: Boolean = false)

    private val _weather = MutableStateFlow(WeatherUi(weatherSource?.cached(), enabled = weatherSource != null))
    val weather: StateFlow<WeatherUi> = _weather.asStateFlow()
    private var weatherJob: Job? = null

    // The command runner sees the view model's weather; everything else goes to the app source.
    private val actions = object : LauncherActions by source {
        override fun currentWeather() = _weather.value.weather
        override fun weatherProblem() = _weather.value.problem
        override fun refreshWeather() = this@LauncherViewModel.refreshWeather(force = true)
        override fun playGame(game: TermuxGame): GameLaunch = source.playGame(game).also {
            if (it == GameLaunch.NEEDS_PERMISSION) {
                waitingGame = game
                _askTermux.tryEmit(Unit)
            }
        }
    }

    /** The game that is waiting for the user to allow running commands in Termux. */
    private var waitingGame: TermuxGame? = null
    private val _askTermux = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires when Android should ask to let the launcher run commands in Termux. */
    val askTermux: SharedFlow<Unit> = _askTermux.asSharedFlow()

    /** The answer to [askTermux]: once allowed, the waiting game starts. */
    fun termuxAnswered(allowed: Boolean) {
        val game = waitingGame ?: return
        waitingGame = null
        if (allowed) show(runner.run("play ${game.name}", allApps.value))
    }
    private val runner = CommandRunner(actions, clock = clock).apply {
        stopwatch = source.loadStopwatch()
        irRemotes = source.loadIrRemotes()
    }

    private val _stopwatch = MutableStateFlow(runner.stopwatch)
    private var savedIr = runner.irRemotes

    /** Shown under the clock while it is running or has time on it. */
    val stopwatch: StateFlow<Stopwatch> = _stopwatch.asStateFlow()

    fun now(): Long = clock()

    val query = MutableStateFlow("")

    private val _output = MutableStateFlow<List<OutputLine>>(emptyList())

    /**
     * Lines printed above the prompt by the last command only; each command
     * replaces the one before so the small screen never fills up. Every
     * output clears itself after [lingerMs] (longer for longer output such as
     * help). Errors also clear as soon as the user types again; other output
     * stays while the user types (help is a reference) and its countdown
     * starts over with each keystroke.
     */
    val output: StateFlow<List<OutputLine>> = _output.asStateFlow()
    private var lingerJob: Job? = null

    private val _hack = MutableStateFlow<List<HackLine>?>(null)

    /** The `hack` joke's script while its screen is showing, else null. */
    val hack: StateFlow<List<HackLine>?> = _hack.asStateFlow()

    /** Closes the hack screen. */
    fun endHack() {
        _hack.value = null
    }

    /** The IR remote shown full screen, and the last line its buttons printed. */
    data class RemoteUi(val remote: IrRemote, val status: OutputLine? = null)

    private val _remote = MutableStateFlow<RemoteUi?>(null)
    val remote: StateFlow<RemoteUi?> = _remote.asStateFlow()

    private var remoteStatusJob: Job? = null

    /** A button on the remote screen. Its status line goes back to the hint after a few seconds. */
    fun pressIr(button: String) {
        val ui = _remote.value ?: return
        val b = ui.remote.button(button) ?: return
        val status = runner.pressIr(ui.remote, b)
        _remote.value = ui.copy(status = status)
        remoteStatusJob?.cancel()
        remoteStatusJob = viewModelScope.launch {
            delay(lingerMs(listOf(status)))
            _remote.value?.let { if (it.status === status) _remote.value = it.copy(status = null) }
        }
    }

    fun closeRemote() {
        _remote.value = null
    }

    private val _heli = MutableStateFlow<SymaChannel?>(null)

    /** The channel of the helicopter controller while it is showing, else null. */
    val heli: StateFlow<SymaChannel?> = _heli.asStateFlow()

    /** One frame of the helicopter stream; the controller screen calls this every [SymaFrame.PERIOD_MS]. */
    fun sendHeli(frame: SymaFrame) {
        actions.transmitIr(frame.signal())
    }

    fun closeHeli() {
        _heli.value = null
    }

    val visibleApps: StateFlow<List<AppEntry>> =
        combine(allApps, query) { apps, q -> AppFilter.filter(apps, CommandParser.filterText(q)) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** `= 14` while the prompt holds a sum such as `2+3*4`, else null. */
    val calcPreview: StateFlow<String?> =
        query.map { runner.calcPreview(it) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val unwatch = source.watch { refresh() }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            allApps.value = withContext(io) { AppSorter.sort(source.load()) }
        }
    }

    /**
     * Fetches weather if the last one is older than [WEATHER_MAX_AGE_MINUTES],
     * or now when [force] is set. Called when the home screen becomes visible
     * and every half hour while it stays visible; never in the background.
     */
    fun refreshWeather(force: Boolean = false) {
        val source = weatherSource ?: return
        if (!source.hasLocationPermission()) {
            _weather.value = _weather.value.copy(problem = NEEDS_LOCATION)
            return
        }
        val last = _weather.value.weather?.updated
        val fresh = last != null && last.plusMinutes(WEATHER_MAX_AGE_MINUTES).isAfter(wallClock())
        if ((fresh && !force) || weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            _weather.value = try {
                _weather.value.copy(weather = source.fetch(), problem = null)
            } catch (e: WeatherException) {
                _weather.value.copy(problem = e.message)
            }
        }
    }

    /** Typing at the prompt. A new keystroke dismisses a showing error and keeps other output up a little longer. */
    fun type(text: String) {
        if (text.isNotEmpty() && hasError()) clearOutput()
        else if (text != query.value && _output.value.isNotEmpty()) startLinger()
        query.value = text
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
        _hack.value = null
        _remote.value = null
        _heli.value = null
        query.value = ""
        clearOutput()
    }

    /**
     * The IR Remote entry in the app list: starts fresh, runs `ir` to show
     * the blaster and the remotes, and leaves `ir ` typed so a remote's
     * name opens it.
     */
    fun openIrRemote() {
        reset()
        show(runner.run("ir", allApps.value))
        query.value = "ir "
    }

    private fun hasError() = _output.value.any { it.kind == OutputLine.Kind.ERROR }

    private fun clearOutput() {
        lingerJob?.cancel()
        _output.value = emptyList()
    }

    private fun show(result: CommandRunner.Result) {
        if (runner.stopwatch != _stopwatch.value) {
            _stopwatch.value = runner.stopwatch
            source.saveStopwatch(runner.stopwatch)
        }
        result.hack?.let { _hack.value = it }
        result.remote?.let { _remote.value = RemoteUi(it) }
        result.heli?.let { _heli.value = it }
        if (runner.irRemotes != savedIr) {
            savedIr = runner.irRemotes
            source.saveIrRemotes(savedIr)
        }
        // Only the latest command's lines are kept (an empty Enter keeps what is there).
        if (result.lines.isEmpty() && !result.clear) return
        _output.value = result.lines.takeLast(MAX_OUTPUT_LINES)
        startLinger()
    }

    /** (Re)starts the countdown that clears the output now showing. */
    private fun startLinger() {
        lingerJob?.cancel()
        val shown = _output.value
        if (shown.isEmpty()) return
        lingerJob = viewModelScope.launch {
            delay(lingerMs(shown))
            if (_output.value === shown) _output.value = emptyList()
        }
    }

    init {
        // After a crash, say so once; `crash` shows what happened.
        if (source.takeCrashNotice()) {
            _output.value = CrashReport.NOTICE.map { OutputLine(it, OutputLine.Kind.ERROR) }
            startLinger()
        }
    }

    override fun onCleared() {
        unwatch()
    }

    companion object {
        const val WEATHER_MAX_AGE_MINUTES = 30L

        /** Shown under the clock until location is allowed; tapping it asks. Fits the screen. */
        const val NEEDS_LOCATION = "weather: tap to allow"

        /** Enough for the help text plus its echo line, with room to grow. */
        const val MAX_OUTPUT_LINES = 48
    }
}
