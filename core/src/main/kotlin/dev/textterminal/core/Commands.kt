package dev.textterminal.core

/**
 * What the launcher can do to the phone. The Android app implements this;
 * tests use a fake that records calls.
 */
interface LauncherActions {
    fun launch(app: AppEntry)

    /** Asks Android to uninstall [app]. Android shows its own confirmation. */
    fun uninstall(app: AppEntry)
    fun showInfo(app: AppEntry)
    fun openSettings()

    /** Turns the flashlight on or off; null toggles. Returns the new state, or null if there is no flashlight. */
    fun setFlashlight(on: Boolean?): Boolean?

    /** Media volume, 0 to 100. */
    fun volumePercent(): Int
    fun setVolumePercent(percent: Int)

    /** Screen brightness, 0 to 100. Setting it turns adaptive brightness off. */
    fun brightnessPercent(): Int
    fun setBrightnessPercent(percent: Int): Outcome

    fun setRinger(mode: RingerMode): Outcome

    /**
     * The Jelly Star's rear LED settings as short name/value pairs, or null on
     * phones without them. Reading needs no permission; changing them is
     * reserved for the phone's own LED app.
     */
    fun ledStatus(): List<Pair<String, String>>?

    /** Opens the phone's own LED settings screen. False if there is none. */
    fun openLedSettings(): Boolean

    /**
     * Starts a countdown in the phone's Clock app, which rings even if the
     * launcher is closed. False if no clock app handles timers.
     */
    fun startTimer(seconds: Int, label: String?): Boolean

    /** Opens the Clock app's timers. False if there is none. */
    fun showTimers(): Boolean

    /** The next alarm any app has set, in local time, or null. */
    fun nextAlarm(): java.time.LocalDateTime?

    /** Asks the Clock app to add an alarm without opening it. False if there is no clock app. */
    fun setAlarm(spec: AlarmSpec): Boolean

    /** Opens the Clock app's alarm list, where alarms can be edited. */
    fun showAlarms(): Boolean

    /** Asks the Clock app to turn off an alarm. It may ask which one if several match. */
    fun dismissAlarm(target: AlarmTarget): Boolean

    /** Snoozes the alarm that is ringing now. */
    fun snoozeAlarm(): Boolean

    /** The latest weather, or null if there is none yet. */
    fun currentWeather(): Weather? = null

    /** Why there is no weather (e.g. location not allowed), or null. */
    fun weatherProblem(): String? = null

    /** Fetches fresh weather now; it shows up under the clock when it arrives. */
    fun refreshWeather() {}

    /**
     * Draws [style] and sets it as the lock and home screen wallpapers, in the
     * background. False if this phone does not let apps set wallpapers.
     */
    fun setWallpaper(style: WallpaperStyle): Boolean = false

    /**
     * Opens the app store: searching for [query], or its front page when
     * [query] is null. False if no store or browser could open it.
     */
    fun findInStore(query: String?): Boolean = false

    /**
     * Opens Signal Viewer (cell, GNSS, Wi-Fi and Bluetooth), on [section]
     * or on all of them when null. False if it could not open.
     */
    fun openSignal(section: SignalSection?): Boolean = false

    /** Opens NFC Reader. False if it could not open. */
    fun openNfc(): Boolean = false

    /** Opens System Monitor on [section], or on all of it when null. False if it could not open. */
    fun openSysMon(section: SysSection?): Boolean = false

    /** Opens Sensor Viewer, on [section] or on every sensor when null. False if it could not open. */
    fun openSensors(section: SensorSection?): Boolean = false

    /** Opens BLE Scanner, on its tracker list when [trackersOnly]. False if it could not open. */
    fun openBle(trackersOnly: Boolean): Boolean = false

    /**
     * Opens Network Tools on [tab] (all tabs when null), running it on
     * [host] when given. False if it could not open.
     */
    fun openNetTools(tab: NetTab?, host: String?): Boolean = false

    /** Opens Sky and Time on [section], or on all of it when null. False if it could not open. */
    fun openSky(section: SkySection?): Boolean = false

    /**
     * Opens ATC Radio on [tab] (its own choice when null), on the airport
     * [airport] (an ICAO or IATA code) when given. False if it could not open.
     */
    fun openAtc(airport: String?, tab: AtcTab?): Boolean = false

    /**
     * Opens Flight Radar on [view] (map and list when null), at [rangeNm]
     * when given. False if it could not open.
     */
    fun openRadar(view: RadarView?, rangeNm: Int?): Boolean = false

    /** The phone's IR blaster, or null if it has none. */
    fun irInfo(): IrInfo? = null

    /** Opens Audio Scope, the microphone spectrum analyser and dB meter. False if it could not open. */
    fun openAudioScope(): Boolean = false

    /** Sends [signal] from the IR blaster without waiting for it. False if it could not be sent. */
    fun transmitIr(signal: IrSignal): Boolean = false

    /**
     * Status bar icon slots hidden now (see [StatusIcons]), or null when the
     * phone won't say and the launcher has no saved copy.
     */
    fun hiddenStatusIcons(): Set<String>? = null

    /**
     * Hides exactly [slots] from the status bar; null restores the phone's
     * default. False when the one-time adb grant of WRITE_SECURE_SETTINGS is missing.
     */
    fun setHiddenStatusIcons(slots: Set<String>?): Boolean = false

    /** This app's package name, for the adb grant line. */
    fun ownPackage(): String = "dev.textterminal.launcher"

    /**
     * Starts [game] in a new Termux session, installing it there first if
     * needed. Says why not when Termux is missing or not allowed yet.
     */
    fun playGame(game: TermuxGame): GameLaunch = GameLaunch.NO_TERMUX

    /** The installed version name, e.g. `1.0.0`, for `about`. */
    fun appVersion(): String = ""

    /** The last crash the app saved (see [CrashReport]), or null if none. */
    fun lastCrash(): String? = null

    /** Forgets the saved crash. */
    fun clearCrash() {}

    /**
     * Whether the launcher may read notifications, for the counts in the app
     * list. Null on phones where there is no such setting.
     */
    fun badgesAllowed(): Boolean? = null

    /** Opens Android's notification access screen. False if there is none. */
    fun openBadgeSettings(): Boolean = false
}

enum class StopwatchAction { START, STOP, LAP, RESET }

enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** Result of a phone setting change that may need a one-time permission. */
enum class Outcome {
    DONE,

    /** Android needs the user to allow it once; the grant screen has been opened. */
    NEEDS_PERMISSION,
}

/** One line printed above the prompt. */
data class OutputLine(val text: String, val kind: Kind) {
    enum class Kind { ECHO, INFO, ERROR }
}

/** A parsed prompt line. */
sealed interface Command {
    /** Not a command: plain text filters the list, and Enter opens the top match. */
    data class Search(val text: String) : Command

    /** A command that acts on one app, such as `rm camera`. */
    data class OnApp(val verb: AppVerb, val target: String) : Command

    data object Settings : Command

    /** `flashlight`, `flashlight on`, `flashlight off`; [on] is null to toggle. */
    data class Flashlight(val on: Boolean?) : Command

    /** `volume` reports; `volume 40` sets. Null [percent] means report. */
    data class Volume(val percent: Int?) : Command
    data class Brightness(val percent: Int?) : Command

    data class Ringer(val mode: RingerMode) : Command

    /** `leds` shows the rear LED settings; `leds settings` opens the LED app. */
    data class Leds(val open: Boolean) : Command

    /** `badges` says if notification counts are on; `badges settings` opens notification access. */
    data class BadgesCmd(val open: Boolean) : Command

    /** `timer` shows timers; `timer 5m tea` starts one. */
    data class Timer(val seconds: Int?, val label: String?) : Command

    /** `sw`, `sw start|stop|lap|reset`. Null [action] shows the time. */
    data class StopwatchCmd(val action: StopwatchAction?) : Command

    data class Alarm(val action: AlarmAction) : Command

    /** `weather` prints details; `weather refresh` fetches now. */
    data class WeatherCmd(val refresh: Boolean) : Command

    /** `wallpaper` puts the divider and prompt on the lock screen; `wallpaper plain` sets the plain background. */
    data class Wallpaper(val style: WallpaperStyle) : Command

    /** `hack [target]`: the joke movie-hacking screen. Null [target] picks one. */
    data class Hack(val target: String?) : Command

    /** `add` opens the app store; `add <name>` searches it for new apps. */
    data class Add(val query: String?) : Command

    /**
     * `sigview` opens Signal Viewer on every radio; `sigview wifi` (or cell,
     * gps, bt) on one. Not `signal`, so typing that still opens the Signal app.
     */
    data class Signal(val section: SignalSection?) : Command

    /** `nfcview`: NFC Reader. Not `nfc`, so an app with NFC in its name still comes up. */
    data object Nfc : Command

    /** `sysmon` opens System Monitor; `sysmon batt` (or cpu, mem, disk, temp) on one part. */
    data class SysMon(val section: SysSection?) : Command

    /** `scope`: Audio Scope, the mic spectrum analyser and dB meter. */
    data object Scope : Command

    /** `sensors` opens Sensor Viewer; `sensors lvl` (or imu, mag, env) on one tab. */
    data class Sensors(val section: SensorSection?) : Command

    /** `blescan` opens BLE Scanner; `blescan trackers` opens it on the tracker detector. */
    data class Ble(val trackersOnly: Boolean) : Command

    /** `nettools`, `nettools ping 1.1.1.1`, `nettools lan`: the Network Tools app. */
    data class NetTools(val tab: NetTab?, val host: String?) : Command

    /** `sky` opens Sky and Time; `sky sun` (or moon, planets, events, iss, clock) on one part. */
    data class Sky(val section: SkySection?) : Command

    /** `atc`, `atc ksfo`, `atc wx`, `atc egll freq`: ATC Radio. */
    data class Atc(val airport: String?, val tab: AtcTab?) : Command

    /** `radar` opens Flight Radar; `radar map`, `radar list`, `radar 50` (nm) or both. */
    data class Radar(val view: RadarView?, val rangeNm: Int?) : Command

    /** `games`: the text-mode games that `play` starts in Termux. */
    data object GameList : Command

    /** `play nethack`, or a bare `nethack`: starts a game in Termux. */
    data class Play(val game: TermuxGame) : Command

    /** `ir ...`: the IR remote. */
    data class Ir(val action: IrAction) : Command

    /** `icon`, `icon hide alarm`, `icon show wifi`: status bar icons. */
    data class Icon(val action: IconAction) : Command

    /**
     * `calc 2+3*4`, `= 2+3*4`, or a bare `2+3*4`: the calculator.
     * `calc help` (or a lone `=`) shows its help.
     */
    data class Calc(val expr: String) : Command

    /** A known command used wrongly, such as `volume loud`. */
    data class Usage(val message: String) : Command
    data object Clear : Command

    /** `about`: version, licence and data credits. */
    data object About : Command

    /** `crash` shows the last saved crash; `crash clear` forgets it. */
    data class Crash(val clear: Boolean) : Command
    data object Help : Command
}

enum class AppVerb(val names: List<String>) {
    OPEN(listOf("open")),
    REMOVE(listOf("rm", "uninstall")),
    INFO(listOf("info")),
}

object CommandParser {
    private val noArg = mapOf(
        "settings" to Command.Settings,
        "clear" to Command.Clear,
        "help" to Command.Help,
        "about" to Command.About,
    )
    private val verbs = AppVerb.entries.flatMap { v -> v.names.map { it to v } }.toMap()

    /**
     * Reads the prompt. A line is a command only when its first word is a
     * command name; anything else is a search, so typing an app's name still
     * works as before.
     */
    fun parse(input: String): Command {
        val text = input.trim()
        val word = text.substringBefore(' ').lowercase()
        val rest = text.substringAfter(' ', missingDelimiterValue = "").trim()
        verbs[word]?.let { return Command.OnApp(it, rest) }
        if (rest.isEmpty()) noArg[word]?.let { return it }
        if (word == "add" || word == "install") return Command.Add(rest.ifEmpty { null })
        if (word == "timer") return parseTimer(rest)
        if (word == "alarm" || word == "alarms") return AlarmParser.parse(rest)
        if (word == "weather" || word == "wx") {
            return when (rest.lowercase()) {
                "" -> Command.WeatherCmd(refresh = false)
                "refresh", "update", "now" -> Command.WeatherCmd(refresh = true)
                else -> Command.Usage("usage: weather [refresh]")
            }
        }
        if (word == "crash") {
            return when (rest.lowercase()) {
                "" -> Command.Crash(clear = false)
                "clear" -> Command.Crash(clear = true)
                else -> Command.Usage("usage: crash [clear]")
            }
        }
        if (word == "hack") return Command.Hack(rest.ifEmpty { null })
        if (word == "sigview") {
            if (rest.isEmpty()) return Command.Signal(null)
            return SignalSection.named(rest)?.let { Command.Signal(it) } ?: Command.Usage(SIGNAL_USAGE)
        }
        if (word == "nfcview") return if (rest.isEmpty()) Command.Nfc else Command.Usage("usage: nfcview")
        if (word == "sysmon") {
            if (rest.isEmpty()) return Command.SysMon(null)
            return SysSection.named(rest)?.let { Command.SysMon(it) } ?: Command.Usage(SYSMON_USAGE)
        }
        if (word == "scope" && rest.isEmpty()) return Command.Scope
        if (word == "sensors") {
            if (rest.isEmpty()) return Command.Sensors(null)
            return SensorSection.named(rest)?.let { Command.Sensors(it) } ?: Command.Usage(SENSORS_USAGE)
        }
        if (word == "blescan") {
            return when (rest.lowercase()) {
                "" -> Command.Ble(trackersOnly = false)
                "trackers", "tracker", "trk", "tags" -> Command.Ble(trackersOnly = true)
                else -> Command.Usage("usage: blescan [trackers]")
            }
        }
        if (word == "nettools") return parseNetTools(rest)
        if (word == "sky") {
            if (rest.isEmpty()) return Command.Sky(null)
            return SkySection.named(rest)?.let { Command.Sky(it) } ?: Command.Usage(SKY_USAGE)
        }
        if (word == "atc") return parseAtc(rest)
        if (word == "radar") return parseRadar(rest)
        if (word == "games" && rest.isEmpty()) return Command.GameList
        if (word == "play") {
            if (rest.isEmpty()) return Command.Usage("usage: play <game>")
            return Games.named(rest)?.let { Command.Play(it) } ?: Command.Usage("play: no game '$rest'")
        }
        if (rest.isEmpty()) Games.bare(word)?.let { return Command.Play(it) }
        if (word == "ir" || word == "remote") return IrParser.parse(rest)
        if (word == "icon" || word == "icons") return IconParser.parse(rest)
        // `calc` alone stays a search, so it still opens the Calculator app.
        if (word == "calc" && rest.isNotEmpty()) return Command.Calc(rest)
        if (text.startsWith("=")) return Command.Calc(text.drop(1).trim())
        parseDevice(word, rest.lowercase())?.let { return it }
        if (Calc.looksLikeMath(text)) return Command.Calc(text)
        return Command.Search(text)
    }

    private val onWords = setOf("on", "1", "yes")
    private val offWords = setOf("off", "0", "no")

    private fun parseDevice(word: String, arg: String): Command? = when (word) {
        "flashlight", "torch" -> when {
            arg.isEmpty() -> Command.Flashlight(null)
            arg in onWords -> Command.Flashlight(true)
            arg in offWords -> Command.Flashlight(false)
            else -> Command.Usage("usage: $word [on|off]")
        }
        "volume", "vol" -> percentCommand(word, arg) { Command.Volume(it) }
        "brightness" -> percentCommand(word, arg) { Command.Brightness(it) }
        "silence", "mute" -> when {
            arg.isEmpty() || arg in onWords -> Command.Ringer(RingerMode.SILENT)
            arg in offWords -> Command.Ringer(RingerMode.NORMAL)
            else -> Command.Usage("usage: $word [on|off]")
        }
        "vibrate" -> when {
            arg.isEmpty() || arg in onWords -> Command.Ringer(RingerMode.VIBRATE)
            arg in offWords -> Command.Ringer(RingerMode.NORMAL)
            else -> Command.Usage("usage: vibrate [on|off]")
        }
        "stopwatch", "sw" -> when (arg) {
            "" -> Command.StopwatchCmd(null)
            "start", "go" -> Command.StopwatchCmd(StopwatchAction.START)
            "stop", "pause" -> Command.StopwatchCmd(StopwatchAction.STOP)
            "lap", "split" -> Command.StopwatchCmd(StopwatchAction.LAP)
            "reset" -> Command.StopwatchCmd(StopwatchAction.RESET)
            else -> Command.Usage("usage: $word [start|stop|lap|reset]")
        }
        "wallpaper", "wall" -> when (arg) {
            "", "terminal", "set" -> Command.Wallpaper(WallpaperStyle.TERMINAL)
            "plain" -> Command.Wallpaper(WallpaperStyle.PLAIN)
            else -> Command.Usage("usage: wallpaper [plain]")
        }
        "leds", "led" -> when (arg) {
            "" -> Command.Leds(open = false)
            "settings", "set", "open" -> Command.Leds(open = true)
            else -> Command.Usage("usage: leds [settings]")
        }
        "badges", "badge" -> when (arg) {
            "" -> Command.BadgesCmd(open = false)
            "settings", "set", "open", "on", "off" -> Command.BadgesCmd(open = true)
            else -> Command.Usage("usage: badges [settings]")
        }
        else -> null
    }

    private fun parseNetTools(rest: String): Command {
        if (rest.isEmpty()) return Command.NetTools(null, null)
        val tab = NetTab.named(rest.substringBefore(' ')) ?: return Command.Usage(NET_USAGE)
        val host = rest.substringAfter(' ', "").trim().ifEmpty { null }
        if (host != null && !tab.takesHost) return Command.Usage(NET_USAGE)
        return Command.NetTools(tab, host)
    }

    /** `radar`, `radar list`, `radar 50`, `radar map 10`, in either order. */
    private fun parseRadar(rest: String): Command {
        var view: RadarView? = null
        var range: Int? = null
        for (w in rest.split(' ').filter { it.isNotEmpty() }) {
            val nm = w.lowercase().removeSuffix("nm").toIntOrNull()
            when {
                nm != null && range == null && nm in 1..AdsbFeed.MAX_RADIUS_NM -> range = nm
                nm == null && view == null && RadarView.named(w) != null -> view = RadarView.named(w)
                else -> return Command.Usage(RADAR_USAGE)
            }
        }
        return Command.Radar(view, range)
    }

    private const val RADAR_USAGE = "usage: radar [map|list] [nm]"
    private const val NET_USAGE = "usage: nettools [ip|ping|trace|dns|lan] [host]"
    private const val SIGNAL_USAGE = "usage: sigview [cell|gps|wifi|bt]"
    private const val SYSMON_USAGE = "usage: sysmon [cpu|mem|disk|temp|batt]"
    private const val SENSORS_USAGE = "usage: sensors [lvl|imu|mag|env]"

    private fun parseAtc(rest: String): Command {
        var airport: String? = null
        var tab: AtcTab? = null
        for (w in rest.split(' ').filter { it.isNotEmpty() }) {
            val t = AtcTab.named(w)
            when {
                t != null && tab == null -> tab = t
                airport == null && w.length in 3..4 && w.all { it.isLetterOrDigit() && it.code < 128 } ->
                    airport = w.uppercase()
                else -> return Command.Usage(ATC_USAGE)
            }
        }
        return Command.Atc(airport, tab)
    }

    private const val ATC_USAGE = "usage: atc [airport] [near|freq|wx]"

    private const val SKY_USAGE = "usage: sky [sun|moon|planets|events|iss|clock]"

    private const val TIMER_USAGE = "usage: timer 5m [label]"

    /** `5m`, `90s`, `1h30m`, `1:30` (m:ss) or a bare number of minutes, then an optional label. */
    private fun parseTimer(arg: String): Command {
        if (arg.isEmpty()) return Command.Timer(null, null)
        val time = arg.substringBefore(' ').lowercase()
        val label = arg.substringAfter(' ', "").trim().ifEmpty { null }
        val seconds = parseDuration(time) ?: return Command.Usage(TIMER_USAGE)
        if (seconds !in 1..MAX_TIMER_SECONDS) return Command.Usage("timer: 1s to 24h")
        return Command.Timer(seconds, label)
    }

    const val MAX_TIMER_SECONDS = 24 * 60 * 60

    internal fun parseDuration(text: String): Int? {
        text.toIntOrNull()?.let { return it * 60 }
        Regex("""(\d+):(\d{2})""").matchEntire(text)?.let { m ->
            return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        }
        val parts = Regex("""(\d+)([hms])""").findAll(text).toList()
        if (parts.isEmpty() || parts.joinToString("") { it.value } != text) return null
        return parts.sumOf { m ->
            val n = m.groupValues[1].toInt()
            when (m.groupValues[2]) { "h" -> n * 3600; "m" -> n * 60; else -> n }
        }
    }

    private fun percentCommand(word: String, arg: String, make: (Int?) -> Command): Command {
        if (arg.isEmpty()) return make(null)
        val n = arg.removeSuffix("%").trim().toIntOrNull()
        return if (n == null || n !in 0..100) Command.Usage("usage: $word [0-100]") else make(n)
    }

    /**
     * The text the app list should be filtered by while typing. For `rm cam`
     * that is `cam`, so the list shows which apps the command would hit.
     */
    fun filterText(input: String): String = when (val c = parse(input)) {
        is Command.Search -> c.text
        is Command.OnApp -> c.target
        else -> ""
    }
}

/** Finds the one app a command names. */
sealed interface Resolution {
    data class Found(val app: AppEntry) : Resolution
    data object Missing : Resolution
    data object NotFound : Resolution
    data class Ambiguous(val matches: List<AppEntry>) : Resolution
}

fun resolveApp(apps: List<AppEntry>, target: String): Resolution {
    val t = target.trim()
    if (t.isEmpty()) return Resolution.Missing
    apps.filter { it.label.equals(t, ignoreCase = true) }.let { if (it.size == 1) return Resolution.Found(it[0]) }
    val matches = AppFilter.filter(apps, t)
    return when (matches.size) {
        0 -> Resolution.NotFound
        1 -> Resolution.Found(matches[0])
        else -> Resolution.Ambiguous(matches)
    }
}

/**
 * Runs prompt lines. Returns what to print; the caller keeps the output log.
 */
class CommandRunner(
    private val actions: LauncherActions,
    /** Seeds the `hack` joke; tests pass a fixed one. */
    private val random: kotlin.random.Random = kotlin.random.Random.Default,
    /** Today's date, for saying when the next alarm is. */
    private val today: () -> java.time.LocalDate = { java.time.LocalDate.now() },
    /** Monotonic milliseconds, for the stopwatch. Last, so tests can pass it as a trailing lambda. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The stopwatch; the caller saves it if it should survive a restart. */
    var stopwatch: Stopwatch = Stopwatch()

    /** The IR remotes; the caller saves them when they change. */
    var irRemotes: IrRemotes = IrRemotes()

    /** The last calculator result, which `ans` stands for. */
    var calcAnswer: Double = 0.0

    /**
     * What the prompt would work out to if Enter were pressed now, e.g.
     * `= 14`, or null when [input] isn't a calculation or isn't finished.
     */
    fun calcPreview(input: String): String? {
        val c = CommandParser.parse(input) as? Command.Calc ?: return null
        if (c.expr.isBlank()) return null
        val v = Calc.eval(c.expr, calcAnswer) as? Calc.Outcome.Value ?: return null
        return "= ${Calc.format(v.value)}"
    }

    /** RC5's toggle bit, flipped on every press. */
    private var irToggle = false
    /**
     * Result of running a line. [clear] means wipe the log before adding
     * [lines]. [hack] is a script for the full-screen hack joke to play.
     * [remote] is an IR remote to show full screen; [heli] opens the
     * helicopter controller on that channel.
     */
    data class Result(
        val lines: List<OutputLine>,
        val clear: Boolean = false,
        val hack: List<HackLine>? = null,
        val remote: IrRemote? = null,
        val heli: SymaChannel? = null,
    )

    /** Runs [input]; every line it prints is wrapped to fit the screen ([PromptText.WIDTH]). */
    fun run(input: String, apps: List<AppEntry>): Result = fitted(runLine(input, apps))

    private fun fitted(r: Result): Result {
        if (r.lines.none { it.kind != OutputLine.Kind.ECHO && it.text.length > PromptText.WIDTH }) return r
        return r.copy(
            lines = r.lines.flatMap { line ->
                if (line.kind == OutputLine.Kind.ECHO) listOf(line) else PromptText.wrap(line.text).map { OutputLine(it, line.kind) }
            },
        )
    }

    private fun runLine(input: String, apps: List<AppEntry>): Result {
        val echo = OutputLine("> ${input.trim()}", OutputLine.Kind.ECHO)
        return when (val c = CommandParser.parse(input)) {
            is Command.Search -> {
                if (c.text.isEmpty()) return Result(emptyList())
                val top = AppFilter.filter(apps, c.text).firstOrNull()
                if (top == null) {
                    Result(listOf(echo, error("no app '${c.text}'")))
                } else {
                    actions.launch(top)
                    Result(emptyList())
                }
            }
            is Command.OnApp -> when (val r = resolveApp(apps, c.target)) {
                is Resolution.Found -> Result(listOf(echo) + apply(c.verb, r.app))
                Resolution.Missing -> Result(listOf(echo, error("${c.verb.names[0]}: which app?"), info("e.g. ${c.verb.names[0]} camera")))
                Resolution.NotFound -> Result(listOf(echo, error("${c.verb.names[0]}: no app '${c.target}'")))
                is Resolution.Ambiguous -> Result(
                    listOf(
                        echo,
                        error("${c.verb.names[0]}: ${r.matches.size} apps match"),
                        info("  ${r.matches.take(4).joinToString(", ") { it.label }}${if (r.matches.size > 4) ", …" else ""}"),
                        info("type more, or tap one"),
                    ),
                )
            }
            Command.Settings -> {
                actions.openSettings()
                Result(listOf(echo))
            }
            is Command.Flashlight -> when (actions.setFlashlight(c.on)) {
                true -> Result(listOf(echo, info("flashlight: on")))
                false -> Result(listOf(echo, info("flashlight: off")))
                null -> Result(listOf(echo, error("flashlight: none")))
            }
            is Command.Volume -> {
                c.percent?.let(actions::setVolumePercent)
                Result(listOf(echo, info("volume: ${actions.volumePercent()}%")))
            }
            is Command.Brightness -> {
                if (c.percent == null) {
                    Result(listOf(echo, info("brightness: ${actions.brightnessPercent()}%")))
                } else {
                    when (actions.setBrightnessPercent(c.percent)) {
                        Outcome.DONE -> Result(listOf(echo, info("brightness: ${c.percent}%")))
                        Outcome.NEEDS_PERMISSION -> Result(listOf(echo, error("brightness: allow"), info("Modify system settings"), info("then run it again")))
                    }
                }
            }
            is Command.Ringer -> when (actions.setRinger(c.mode)) {
                Outcome.DONE -> Result(listOf(echo, info("ringer: ${c.mode.name.lowercase()}")))
                Outcome.NEEDS_PERMISSION -> Result(listOf(echo, error("ringer: allow Do Not"), info("Disturb access, then"), info("run it again")))
            }
            is Command.Leds -> if (c.open) {
                if (actions.openLedSettings()) Result(listOf(echo)) else Result(listOf(echo, error("leds: none on phone")))
            } else {
                val status = actions.ledStatus()
                if (status == null) {
                    Result(listOf(echo, error("leds: none on phone")))
                } else {
                    Result(listOf(echo) + status.map { (k, v) -> info(PromptText.fit("${k.padEnd(11)} $v")) } + info("'leds settings' edits"))
                }
            }
            is Command.BadgesCmd -> Result(listOf(echo) + runBadges(c.open))
            is Command.Timer -> when {
                c.seconds == null ->
                    if (actions.showTimers()) Result(listOf(echo)) else Result(listOf(echo, error("timer: no clock app")))
                actions.startTimer(c.seconds, c.label) ->
                    Result(listOf(echo, info("timer: ${formatDuration(c.seconds)}${c.label?.let { " ($it)" } ?: ""}")))
                else -> Result(listOf(echo, error("timer: no clock app")))
            }
            is Command.Alarm -> Result(listOf(echo) + runAlarm(c.action))
            is Command.WeatherCmd -> if (c.refresh) {
                actions.refreshWeather()
                Result(listOf(echo, info("weather: updating")))
            } else {
                val w = actions.currentWeather()
                val problem = actions.weatherProblem()
                when {
                    w != null -> Result(listOf(echo) + WeatherFormat.details(w).map(::info) + listOfNotNull(problem?.let(::error)))
                    problem != null -> Result(listOf(echo, error(problem)))
                    else -> Result(listOf(echo, info("weather: loading")))
                }
            }
            is Command.Add -> when {
                !actions.findInStore(c.query) -> Result(listOf(echo, error("add: no app store")))
                c.query == null -> Result(listOf(echo))
                else -> Result(listOf(echo, info("add: finding '${c.query}'")))
            }
            is Command.StopwatchCmd -> Result(listOf(echo) + runStopwatch(c.action))
            is Command.Wallpaper -> if (actions.setWallpaper(c.style)) {
                Result(listOf(echo, info("wallpaper: setting")))
            } else {
                Result(listOf(echo, error("wallpaper: not allowed")))
            }
            is Command.Hack -> Result(listOf(echo, info("hack: just kidding :)")), hack = HackScript.generate(c.target, random))
            is Command.Signal -> if (actions.openSignal(c.section)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("sigview: not available")))
            }
            Command.Nfc -> if (actions.openNfc()) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("nfcview: not available")))
            }
            is Command.SysMon -> if (actions.openSysMon(c.section)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("sysmon: not available")))
            }
            Command.Scope -> if (actions.openAudioScope()) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("scope: not available")))
            }
            is Command.Sensors -> if (actions.openSensors(c.section)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("sensors: not available")))
            }
            is Command.Ble -> if (actions.openBle(c.trackersOnly)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("blescan: not available")))
            }
            is Command.NetTools -> if (actions.openNetTools(c.tab, c.host)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("nettools: unavailable")))
            }
            is Command.Sky -> if (actions.openSky(c.section)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("sky: not available")))
            }
            is Command.Atc -> if (actions.openAtc(c.airport, c.tab)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("atc: not available")))
            }
            is Command.Radar -> if (actions.openRadar(c.view, c.rangeNm)) {
                Result(listOf(echo))
            } else {
                Result(listOf(echo, error("radar: not available")))
            }
            Command.GameList -> Result(listOf(echo) + Games.list().map(::info))
            is Command.Play -> when (actions.playGame(c.game)) {
                GameLaunch.STARTED -> Result(listOf(echo))
                GameLaunch.NO_TERMUX -> Result(listOf(echo, error("${c.game.name}: needs Termux"), info("get it from F-Droid")))
                GameLaunch.NEEDS_PERMISSION -> Result(listOf(echo, error("${c.game.name}: allow Termux"), info("then it starts")))
            }
            is Command.Ir -> runIr(c.action, echo)
            is Command.Icon -> Result(listOf(echo) + runIcon(c.action))
            is Command.Calc -> Result(listOf(echo) + runCalc(c.expr))
            is Command.Usage -> Result(listOf(echo, error(c.message)))
            Command.Clear -> Result(emptyList(), clear = true)
            Command.Help -> Result(listOf(echo) + HELP.map(::info))
            Command.About -> Result(listOf(echo) + About.lines(actions.appVersion()).map(::info))
            is Command.Crash -> Result(listOf(echo) + runCrash(c.clear))
        }
    }

    /**
     * Runs the typed command on a tapped app. `rm ` then tapping Camera
     * removes Camera; with no command typed, a tap opens the app.
     */
    fun runOnTap(input: String, app: AppEntry): Result {
        val c = CommandParser.parse(input)
        if (c !is Command.OnApp) {
            actions.launch(app)
            return Result(emptyList())
        }
        val echo = OutputLine("> ${c.verb.names[0]} ${app.label}", OutputLine.Kind.ECHO)
        return fitted(Result(listOf(echo) + apply(c.verb, app)))
    }

    private fun apply(verb: AppVerb, app: AppEntry): List<OutputLine> = when (verb) {
        AppVerb.OPEN -> {
            actions.launch(app)
            emptyList()
        }
        AppVerb.INFO -> {
            actions.showInfo(app)
            emptyList()
        }
        AppVerb.REMOVE -> if (!app.removable) {
            listOf(error("rm: can't, system app"))
        } else {
            actions.uninstall(app)
            listOf(info("rm: removing ${app.label}"), info("confirm on screen"))
        }
    }

    private fun runCalc(expr: String): List<OutputLine> {
        if (expr.isBlank() || expr.equals("help", ignoreCase = true)) return Calc.HELP.map(::info)
        return when (val r = Calc.eval(expr, calcAnswer)) {
            is Calc.Outcome.Value -> {
                calcAnswer = r.value
                listOf(info("= ${Calc.format(r.value)}"))
            }
            is Calc.Outcome.Error -> listOf(error("calc: ${r.message}"))
        }
    }

    private fun runAlarm(action: AlarmAction): List<OutputLine> {
        val noClock = listOf(error("alarm: no clock app"))
        return when (action) {
            AlarmAction.ShowNext -> {
                val next = actions.nextAlarm()
                listOf(info(if (next == null) "alarm: none set" else "next: ${AlarmParser.formatNext(next, today())}"), info("'alarm list' for all"))
            }
            AlarmAction.Help -> AlarmParser.HELP.map(::info)
            AlarmAction.List -> if (actions.showAlarms()) emptyList() else noClock
            AlarmAction.Snooze -> if (actions.snoozeAlarm()) emptyList() else noClock
            is AlarmAction.Set -> {
                val s = action.spec
                if (!actions.setAlarm(s)) return noClock
                val repeat = if (s.days.isEmpty()) "once" else AlarmParser.formatDays(s.days)
                listOf(info("alarm: ${AlarmParser.formatTime(s.hour, s.minute)} $repeat${s.label?.let { " ($it)" } ?: ""}"))
            }
            is AlarmAction.Off -> if (actions.dismissAlarm(action.target)) {
                listOf(info("alarm: sent to Clock"))
            } else {
                noClock
            }
        }
    }

    private fun runIr(action: IrAction, echo: OutputLine): Result {
        fun lines(vararg l: OutputLine) = Result(listOf(echo) + l)
        fun noRemote(name: String) = lines(error("ir: no remote '$name'"), info("'ir' lists them"))
        return when (action) {
            IrAction.Help -> Result(listOf(echo) + IrRemotes.HELP.map(::info))
            IrAction.Status -> {
                val blaster = actions.irInfo()
                val state = when {
                    blaster == null -> error("ir: no IR blaster")
                    blaster.frequencies.isEmpty() -> info("ir: ready")
                    else -> info("ir: ready ${formatKhz(blaster.frequencies)}")
                }
                Result(
                    listOf(echo, state) +
                        irRemotes.all.map { info("  ${it.name.padEnd(10)} ${it.buttons.size} btn") } +
                        info("'ir help' for more"),
                )
            }
            is IrAction.Open -> {
                val r = irRemotes.find(action.remote) ?: return noRemote(action.remote)
                Result(listOf(echo), remote = r)
            }
            is IrAction.Send -> {
                val r = irRemotes.find(action.remote) ?: return noRemote(action.remote)
                val b = r.button(action.button)
                    ?: return lines(error("ir: no button '${action.button}'"), info("see 'ir show ${r.name}'"))
                lines(pressIr(r, b))
            }
            is IrAction.Show -> {
                val r = irRemotes.find(action.remote) ?: return noRemote(action.remote)
                Result(listOf(echo) + r.buttons.map { info(fit("${it.name.padEnd(6)} ${it.code.format()}")) })
            }
            is IrAction.Heli -> if (actions.irInfo() == null) {
                lines(error("ir: no IR blaster"))
            } else {
                Result(listOf(echo, info("heli: channel ${action.channel.name.lowercase()}")), heli = action.channel)
            }
            is IrAction.Add -> {
                irRemotes = irRemotes.put(action.remote, action.button, action.code)
                lines(info("ir: saved ${action.remote} ${action.button}"))
            }
            is IrAction.Remove -> {
                val r = irRemotes.saved.firstOrNull { it.name == action.remote }
                when {
                    r == null && irRemotes.find(action.remote) != null -> lines(error("ir: built-in remote"))
                    r == null -> noRemote(action.remote)
                    action.button != null && r.button(action.button) == null -> lines(error("ir: no button '${action.button}'"))
                    else -> {
                        irRemotes = irRemotes.remove(action.remote, action.button)
                        lines(info("ir: removed ${action.remote}${action.button?.let { " $it" } ?: ""}"))
                    }
                }
            }
        }
    }

    private fun runIcon(action: IconAction): List<OutputLine> {
        val noGrant = StatusIcons.grantLines(actions.ownPackage()).mapIndexed { i, t -> if (i == 0) error(t) else info(t) }
        fun shown(hidden: Set<String>) =
            if (hidden.isEmpty()) listOf(info("icon: none hidden")) else listOf(info("hidden:")) + hidden.sorted().map { info("  $it") }
        return when (action) {
            IconAction.Help -> StatusIcons.HELP.map(::info)
            IconAction.Names -> StatusIcons.wrap(StatusIcons.KNOWN).map(::info)
            IconAction.List -> {
                val hidden = actions.hiddenStatusIcons() ?: return listOf(info("icon: unknown"), info("'icon help' for more"))
                shown(hidden) + info("'icon help' for more")
            }
            IconAction.Reset -> if (actions.setHiddenStatusIcons(null)) listOf(info("icon: phone default")) else noGrant
            is IconAction.Set -> {
                val before = actions.hiddenStatusIcons() ?: StatusIcons.DEFAULT_HIDDEN
                val after = if (action.hide) before + action.slots else before - action.slots.toSet()
                if (!actions.setHiddenStatusIcons(after)) return noGrant
                val verb = if (action.hide) "hid" else "showing"
                listOf(info(fit("icon: $verb ${action.slots.joinToString(" ")}")))
            }
        }
    }

    /** Sends one button; the remote screen calls this for each tap. Returns the line to show. */
    fun pressIr(remote: IrRemote, button: IrButton): OutputLine {
        val blaster = actions.irInfo() ?: return error("ir: no IR blaster")
        val signal = button.code.signal(irToggle)
        irToggle = !irToggle
        if (!blaster.supports(signal.frequencyHz)) return error("ir: ${signal.frequencyHz / 1000} kHz unsupported")
        return if (actions.transmitIr(signal)) info(fit("ir: ${remote.name} ${button.name}")) else error("ir: send failed")
    }

    private fun formatKhz(ranges: List<IntRange>): String {
        val lo = ranges.minOf { it.first } / 1000
        val hi = ranges.maxOf { it.last } / 1000
        return if (lo == hi) "$lo kHz" else "$lo-$hi kHz"
    }

    private fun fit(text: String) = PromptText.fit(text)

    private fun runStopwatch(action: StopwatchAction?): List<OutputLine> {
        val now = clock()
        val sw = stopwatch
        return when (action) {
            null -> if (sw.isReset) {
                listOf(info("sw: 0:00.0 (sw start)"))
            } else {
                listOf(info("sw: ${Stopwatch.format(sw.elapsed(now))}${if (sw.isRunning) "" else " stopped"}")) +
                    sw.laps.mapIndexed { i, t -> info("  lap ${i + 1}  ${Stopwatch.format(t)}") }.takeLast(5)
            }
            StopwatchAction.START -> {
                stopwatch = sw.start(now)
                listOf(info(if (sw.isRunning) "sw: already running" else "sw: started"))
            }
            StopwatchAction.STOP -> {
                stopwatch = sw.stop(now)
                listOf(info(if (sw.isRunning) "sw: ${Stopwatch.format(stopwatch.elapsed(now))}" else "sw: not running"))
            }
            StopwatchAction.LAP -> if (!sw.isRunning) {
                listOf(error("sw: not running"))
            } else {
                stopwatch = sw.lap(now)
                listOf(info("  lap ${stopwatch.laps.size}  ${Stopwatch.format(stopwatch.laps.last())}"))
            }
            StopwatchAction.RESET -> {
                stopwatch = sw.reset()
                listOf(info("sw: reset"))
            }
        }
    }

    private fun runBadges(open: Boolean): List<OutputLine> {
        val allowed = actions.badgesAllowed() ?: return listOf(error("badges: not on phone"))
        if (open) {
            return if (actions.openBadgeSettings()) emptyList() else listOf(error("badges: not on phone"))
        }
        if (allowed) return listOf(info("badges: on"), info("'badges settings' to"), info("turn them off"))
        actions.openBadgeSettings()
        return listOf(error("badges: allow"), info("notification access"), info("for this launcher"))
    }

    private fun runCrash(clear: Boolean): List<OutputLine> {
        if (clear) {
            actions.clearCrash()
            return listOf(info(CrashReport.CLEARED))
        }
        val saved = actions.lastCrash() ?: return listOf(info(CrashReport.NONE))
        return CrashReport.summary(saved).map(::info)
    }

    private fun info(text: String) = OutputLine(text, OutputLine.Kind.INFO)
    private fun error(text: String) = OutputLine(text, OutputLine.Kind.ERROR)

    companion object {
        /** Kept to 22 characters so each line fits the Jelly Star's screen. */
        val HELP = listOf(
            "<text>     find+enter",
            "open <app> open app",
            "rm <app>   uninstall",
            "info <app> app info",
            "add <app>  get an app",
            "flashlight [on|off]",
            "volume     [0-100]",
            "brightness [0-100]",
            "silence    [on|off]",
            "vibrate    [on|off]",
            "timer      5m [label]",
            "alarm      alarm help",
            "weather    [refresh]",
            "sw         stopwatch",
            "leds       [settings]",
            "badges     app counts",
            "wallpaper  [plain]",
            "hack       [target]",
            "sigview    radio info",
            "nfcview    read a tag",
            "sysmon     cpu/mem/bat",
            "scope      audio scope",
            "sensors    tilt+motion",
            "blescan    [trackers]",
            "nettools   ping, dns",
            "sky        sky + time",
            "atc        [airport]",
            "radar      flights",
            "games      ascii games",
            "ir         remote",
            "icon       status bar",
            "calc       2+3*4",
            "settings   android",
            "about      credits",
            "crash      last crash",
            "clear      clear log",
            "help       this list",
        )
    }
}

/** `1h 30m`, `5m`, `1m 30s`, `45s`. */
fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return listOfNotNull(h.takeIf { it > 0 }?.let { "${it}h" }, m.takeIf { it > 0 }?.let { "${it}m" }, s.takeIf { it > 0 }?.let { "${it}s" })
        .joinToString(" ")
}
