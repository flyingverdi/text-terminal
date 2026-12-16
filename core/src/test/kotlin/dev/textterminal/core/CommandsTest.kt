package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class FakeActions : LauncherActions {
    val calls = mutableListOf<String>()
    override fun launch(app: AppEntry) { calls += "launch ${app.label}" }
    override fun uninstall(app: AppEntry) { calls += "uninstall ${app.label}" }
    override fun showInfo(app: AppEntry) { calls += "info ${app.label}" }
    override fun openSettings() { calls += "settings" }

    var torch: Boolean? = false
    var volume = 30
    var brightness = 50
    var needsPermission = false

    override fun setFlashlight(on: Boolean?): Boolean? {
        torch = torch?.let { on ?: !it }
        calls += "flashlight $torch"
        return torch
    }
    override fun volumePercent() = volume
    override fun setVolumePercent(percent: Int) { volume = percent; calls += "volume $percent" }
    override fun brightnessPercent() = brightness
    override fun setBrightnessPercent(percent: Int): Outcome {
        if (needsPermission) return Outcome.NEEDS_PERMISSION
        brightness = percent
        calls += "brightness $percent"
        return Outcome.DONE
    }
    override fun setRinger(mode: RingerMode): Outcome {
        if (needsPermission) return Outcome.NEEDS_PERMISSION
        calls += "ringer $mode"
        return Outcome.DONE
    }

    var leds: List<Pair<String, String>>? = listOf("always on" to "off", "brightness" to "10")
    override fun ledStatus() = leds
    override fun openLedSettings(): Boolean {
        calls += "led settings"
        return leds != null
    }

    var badges: Boolean? = false
    override fun badgesAllowed() = badges
    override fun openBadgeSettings(): Boolean {
        calls += "badge settings"
        return badges != null
    }

    var hasClock = true
    override fun startTimer(seconds: Int, label: String?): Boolean {
        if (hasClock) calls += "timer $seconds $label"
        return hasClock
    }
    override fun showTimers(): Boolean {
        if (hasClock) calls += "show timers"
        return hasClock
    }

    var next: java.time.LocalDateTime? = java.time.LocalDateTime.of(2026, 12, 10, 6, 30)
    override fun nextAlarm() = next
    override fun setAlarm(spec: AlarmSpec): Boolean { if (hasClock) calls += "set $spec"; return hasClock }
    override fun showAlarms(): Boolean { if (hasClock) calls += "show alarms"; return hasClock }
    override fun dismissAlarm(target: AlarmTarget): Boolean { if (hasClock) calls += "off $target"; return hasClock }
    override fun snoozeAlarm(): Boolean { if (hasClock) calls += "snooze"; return hasClock }

    var weather: Weather? = null
    var weatherProblem: String? = null
    override fun currentWeather() = weather
    override fun weatherProblem() = weatherProblem
    override fun refreshWeather() { calls += "refresh weather" }

    var hasStore = true
    override fun findInStore(query: String?): Boolean { if (hasStore) calls += "store $query"; return hasStore }

    var hasSignal = true
    override fun openSignal(section: SignalSection?): Boolean { if (hasSignal) calls += "signal $section"; return hasSignal }
    var hasSensors = true
    override fun openSensors(section: SensorSection?): Boolean { if (hasSensors) calls += "sensors $section"; return hasSensors }

    var hasNfc = true
    override fun openNfc(): Boolean { if (hasNfc) calls += "nfc"; return hasNfc }
    var hasSysMon = true
    override fun openSysMon(section: SysSection?): Boolean { if (hasSysMon) calls += "sysmon $section"; return hasSysMon }

    var hasScope = true
    override fun openAudioScope(): Boolean { if (hasScope) calls += "scope"; return hasScope }

    var hasBle = true
    override fun openBle(trackersOnly: Boolean): Boolean { if (hasBle) calls += "ble $trackersOnly"; return hasBle }

    var hiddenIcons: Set<String>? = setOf("rotate", "headset")
    var canWriteIcons = true
    override fun hiddenStatusIcons() = hiddenIcons
    override fun setHiddenStatusIcons(slots: Set<String>?): Boolean {
        if (!canWriteIcons) return false
        hiddenIcons = slots ?: StatusIcons.DEFAULT_HIDDEN
        calls += "icons ${hiddenIcons?.sorted()}"
        return true
    }
}

private fun app(label: String, removable: Boolean = true) = AppEntry(label, "pkg.$label", "Main", removable)

private val apps = listOf(app("Bandcamp"), app("Calculator"), app("Camera"), app("Maps"), app("Phone", removable = false))

class CommandParserTest {
    @Test
    fun plainTextIsASearch() {
        assertEquals(Command.Search("cam"), CommandParser.parse("cam"))
    }

    @Test
    fun rmAndUninstallAreRemove() {
        assertEquals(Command.OnApp(AppVerb.REMOVE, "camera"), CommandParser.parse("rm camera"))
        assertEquals(Command.OnApp(AppVerb.REMOVE, "camera"), CommandParser.parse("uninstall camera"))
    }

    @Test
    fun commandNamesIgnoreCaseAndExtraSpaces() {
        assertEquals(Command.OnApp(AppVerb.INFO, "google maps"), CommandParser.parse("  INFO   google maps "))
    }

    @Test
    fun hackTakesAnOptionalTarget() {
        assertEquals(Command.Hack(null), CommandParser.parse("hack"))
        assertEquals(Command.Hack("NASA"), CommandParser.parse("HACK  NASA "))
        assertEquals("", CommandParser.filterText("hack nasa"))
    }

    @Test
    fun sigviewTakesAnOptionalSection() {
        assertEquals(Command.Signal(null), CommandParser.parse("sigview"))
        assertEquals(Command.Signal(SignalSection.WIFI), CommandParser.parse("SIGVIEW WiFi"))
        assertEquals(Command.Signal(SignalSection.GNSS), CommandParser.parse("sigview gps"))
        assertEquals(Command.Signal(SignalSection.GNSS), CommandParser.parse("sigview sats"))
        assertEquals(Command.Signal(SignalSection.CELL), CommandParser.parse("sigview cell"))
        assertEquals(Command.Signal(SignalSection.BLUETOOTH), CommandParser.parse("sigview bluetooth"))
        assertIs<Command.Usage>(CommandParser.parse("sigview fm"))
        assertEquals("", CommandParser.filterText("sigview wifi"))
    }

    @Test
    fun nfcviewOpensNfcReaderButNfcIsASearch() {
        assertEquals(Command.Nfc, CommandParser.parse("nfcview"))
        assertEquals(Command.Nfc, CommandParser.parse("NFCVIEW"))
        assertIs<Command.Usage>(CommandParser.parse("nfcview now"))
        assertEquals(Command.Search("nfc"), CommandParser.parse("nfc"))
        assertEquals("", CommandParser.filterText("nfcview"))
    }

    @Test
    fun blescanTakesAnOptionalTrackers() {
        assertEquals(Command.Ble(false), CommandParser.parse("blescan"))
        assertEquals(Command.Ble(true), CommandParser.parse("BLESCAN Trackers"))
        assertEquals(Command.Ble(true), CommandParser.parse("blescan tags"))
        assertIs<Command.Usage>(CommandParser.parse("blescan fm"))
        assertEquals(Command.Search("ble"), CommandParser.parse("ble"))
    }

    @Test
    fun signalAndSigAreSearchesSoTheSignalAppStillOpens() {
        assertEquals(Command.Search("signal"), CommandParser.parse("signal"))
        assertEquals(Command.Search("sig"), CommandParser.parse("sig"))
        assertEquals(Command.Search("signal wifi"), CommandParser.parse("signal wifi"))
    }

    @Test
    fun appCommandWithoutTargetHasEmptyTarget() {
        assertEquals(Command.OnApp(AppVerb.REMOVE, ""), CommandParser.parse("rm"))
    }

    @Test
    fun noArgumentCommands() {
        assertEquals(Command.Help, CommandParser.parse("help"))
        assertEquals(Command.Clear, CommandParser.parse("clear"))
        assertEquals(Command.Settings, CommandParser.parse("Settings"))
    }

    @Test
    fun noArgumentCommandWithExtraWordsIsASearch() {
        assertEquals(Command.Search("help desk"), CommandParser.parse("help desk"))
    }

    @Test
    fun wordsThatOnlyStartLikeCommandsAreSearches() {
        assertEquals(Command.Search("rmusic"), CommandParser.parse("rmusic"))
        assertEquals(Command.Search("information"), CommandParser.parse("information"))
    }

    @Test
    fun filterTextIsTheCommandTarget() {
        assertEquals("cam", CommandParser.filterText("rm cam"))
        assertEquals("cam", CommandParser.filterText("cam"))
        assertEquals("", CommandParser.filterText("help"))
    }
}

class DeviceCommandParserTest {
    private fun p(s: String) = CommandParser.parse(s)

    @Test
    fun flashlight() {
        assertEquals(Command.Flashlight(null), p("flashlight"))
        assertEquals(Command.Flashlight(true), p("flashlight on"))
        assertEquals(Command.Flashlight(false), p("torch OFF"))
        assertIs<Command.Usage>(p("flashlight blue"))
    }

    @Test
    fun percentages() {
        assertEquals(Command.Volume(40), p("volume 40"))
        assertEquals(Command.Volume(40), p("vol 40%"))
        assertEquals(Command.Volume(null), p("volume"))
        assertEquals(Command.Brightness(0), p("brightness 0"))
        assertEquals(Command.Brightness(100), p("brightness 100"))
    }

    @Test
    fun badPercentagesShowUsage() {
        assertEquals(Command.Usage("usage: volume [0-100]"), p("volume 101"))
        assertEquals(Command.Usage("usage: brightness [0-100]"), p("brightness -5"))
        assertEquals(Command.Usage("usage: volume [0-100]"), p("volume loud"))
    }

    @Test
    fun ringerModes() {
        assertEquals(Command.Ringer(RingerMode.SILENT), p("silence"))
        assertEquals(Command.Ringer(RingerMode.SILENT), p("mute on"))
        assertEquals(Command.Ringer(RingerMode.NORMAL), p("silence off"))
        assertEquals(Command.Ringer(RingerMode.VIBRATE), p("vibrate"))
        assertEquals(Command.Ringer(RingerMode.VIBRATE), p("vibrate on"))
        assertEquals(Command.Ringer(RingerMode.NORMAL), p("vibrate off"))
    }

    @Test
    fun leds() {
        assertEquals(Command.Leds(open = false), p("leds"))
        assertEquals(Command.Leds(open = true), p("led settings"))
        assertIs<Command.Usage>(p("leds rainbow"))
    }

    @Test
    fun badgesParse() {
        assertEquals(Command.BadgesCmd(open = false), p("badges"))
        assertEquals(Command.BadgesCmd(open = true), p("badges settings"))
        assertIs<Command.Usage>(p("badges red"))
    }

    @Test
    fun timerDurations() {
        assertEquals(Command.Timer(300, null), p("timer 5m"))
        assertEquals(Command.Timer(300, null), p("timer 5"))
        assertEquals(Command.Timer(90, null), p("timer 90s"))
        assertEquals(Command.Timer(90, null), p("timer 1:30"))
        assertEquals(Command.Timer(5400, null), p("timer 1h30m"))
        assertEquals(Command.Timer(3725, null), p("timer 1H2M5S"))
        assertEquals(Command.Timer(null, null), p("timer"))
    }

    @Test
    fun timerKeepsTheLabelsCase() {
        assertEquals(Command.Timer(240, "Green tea"), p("timer 4m Green tea"))
    }

    @Test
    fun badTimers() {
        assertEquals(Command.Usage("usage: timer 5m [label]"), p("timer soon"))
        assertEquals(Command.Usage("usage: timer 5m [label]"), p("timer 5x"))
        assertEquals(Command.Usage("usage: timer 5m [label]"), p("timer m5"))
        assertEquals(Command.Usage("timer: 1s to 24h"), p("timer 0"))
        assertEquals(Command.Usage("timer: 1s to 24h"), p("timer 25h"))
    }

    @Test
    fun add() {
        assertEquals(Command.Add("signal"), p("add signal"))
        assertEquals(Command.Add("Google Maps"), p("ADD  Google Maps "))
        assertEquals(Command.Add("signal"), p("install signal"))
        assertEquals(Command.Add(null), p("add"))
        assertEquals("", CommandParser.filterText("add signal"))
    }

    @Test
    fun deviceCommandsShowTheFullList() {
        assertEquals("", CommandParser.filterText("volume 40"))
    }
}

class ResolveAppTest {
    @Test
    fun exactNameWinsOverOtherMatches() {
        val list = listOf(app("Maps"), app("Maps Go"))
        assertEquals(Resolution.Found(list[0]), resolveApp(list, "maps"))
    }

    @Test
    fun singlePartialMatchIsFound() {
        assertEquals(Resolution.Found(apps[3]), resolveApp(apps, "map"))
    }

    @Test
    fun severalMatchesAreAmbiguous() {
        val r = resolveApp(apps, "cam")
        assertIs<Resolution.Ambiguous>(r)
        assertEquals(listOf("Camera", "Bandcamp"), r.matches.map { it.label })
    }

    @Test
    fun noMatchAndMissingName() {
        assertEquals(Resolution.NotFound, resolveApp(apps, "xyz"))
        assertEquals(Resolution.Missing, resolveApp(apps, "  "))
    }
}

class CommandRunnerTest {
    private val actions = FakeActions()
    private var now = 0L
    private val runner = CommandRunner(actions, today = { java.time.LocalDate.of(2026, 12, 8) }) { now }

    private fun texts(r: CommandRunner.Result) = r.lines.map { it.text }

    @Test
    fun searchOpensTopMatchSilently() {
        val r = runner.run("cam", apps)
        assertEquals(listOf("launch Camera"), actions.calls)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun addSearchesTheStore() {
        assertEquals(listOf("> add signal", "add: finding 'signal'"), texts(runner.run("add signal", apps)))
        assertEquals(listOf("> add"), texts(runner.run("add", apps)))
        assertEquals(listOf("store signal", "store null"), actions.calls)
    }

    @Test
    fun addWithNoStoreSaysSo() {
        actions.hasStore = false
        assertEquals(listOf("> add signal", "add: no app store"), texts(runner.run("add signal", apps)))
    }

    @Test
    fun searchWithNoMatchPrintsAnError() {
        val r = runner.run("xyz", apps)
        assertEquals(listOf("> xyz", "no app 'xyz'"), texts(r))
        assertEquals(OutputLine.Kind.ERROR, r.lines[1].kind)
        assertTrue(actions.calls.isEmpty())
    }

    @Test
    fun emptyLineDoesNothing() {
        assertTrue(runner.run("   ", apps).lines.isEmpty())
        assertTrue(actions.calls.isEmpty())
    }

    @Test
    fun rmAsksAndroidToUninstall() {
        val r = runner.run("rm calc", apps)
        assertEquals(listOf("uninstall Calculator"), actions.calls)
        assertEquals(listOf("> rm calc", "rm: removing", "  Calculator", "confirm on screen"), texts(r))
    }

    @Test
    fun rmRefusesSystemApps() {
        val r = runner.run("rm phone", apps)
        assertTrue(actions.calls.isEmpty())
        assertEquals("rm: can't, system app", texts(r).last())
        assertEquals(OutputLine.Kind.ERROR, r.lines.last().kind)
    }

    @Test
    fun rmWithSeveralMatchesListsThemAndDoesNothing() {
        val r = runner.run("rm cam", apps)
        assertTrue(actions.calls.isEmpty())
        assertEquals(listOf("rm: 2 apps match", "  Camera, Bandcamp"), texts(r).subList(1, 3))
    }

    @Test
    fun rmWithoutNameExplainsUsage() {
        val r = runner.run("rm", apps)
        assertEquals("rm: which app?", texts(r)[1])
    }

    @Test
    fun rmWithUnknownName() {
        assertEquals("rm: no app 'xyz'", texts(runner.run("rm xyz", apps))[1])
    }

    @Test
    fun openAndInfo() {
        runner.run("open maps", apps)
        runner.run("info maps", apps)
        assertEquals(listOf("launch Maps", "info Maps"), actions.calls)
    }

    @Test
    fun settingsOpensAndroidSettings() {
        runner.run("settings", apps)
        assertEquals(listOf("settings"), actions.calls)
    }

    @Test
    fun flashlightTogglesAndReports() {
        assertEquals("flashlight: on", texts(runner.run("flashlight", apps)).last())
        assertEquals("flashlight: off", texts(runner.run("flashlight", apps)).last())
        assertEquals("flashlight: on", texts(runner.run("flashlight on", apps)).last())
    }

    @Test
    fun flashlightMissing() {
        actions.torch = null
        assertEquals("flashlight: none", texts(runner.run("flashlight", apps)).last())
    }

    @Test
    fun volumeSetsAndReports() {
        assertEquals("volume: 30%", texts(runner.run("volume", apps)).last())
        assertEquals("volume: 70%", texts(runner.run("volume 70", apps)).last())
        assertEquals(listOf("volume 70"), actions.calls)
    }

    @Test
    fun brightnessSetsAndReports() {
        assertEquals("brightness: 50%", texts(runner.run("brightness", apps)).last())
        assertEquals("brightness: 20%", texts(runner.run("brightness 20", apps)).last())
    }

    @Test
    fun brightnessExplainsTheOneTimePermission() {
        actions.needsPermission = true
        val r = runner.run("brightness 20", apps)
        assertEquals(listOf("> brightness 20", "brightness: allow", "Modify system settings", "then run it again"), texts(r))
        assertEquals(OutputLine.Kind.ERROR, r.lines[1].kind)
    }

    @Test
    fun ringerCommands() {
        assertEquals("ringer: silent", texts(runner.run("silence", apps)).last())
        assertEquals("ringer: vibrate", texts(runner.run("vibrate on", apps)).last())
        assertEquals("ringer: normal", texts(runner.run("vibrate off", apps)).last())
    }

    @Test
    fun ringerExplainsDoNotDisturbAccess() {
        actions.needsPermission = true
        assertEquals("ringer: allow Do Not", texts(runner.run("silence", apps))[1])
    }

    @Test
    fun usageErrorsAreShown() {
        val r = runner.run("volume 300", apps)
        assertEquals("usage: volume [0-100]", texts(r).last())
        assertEquals(OutputLine.Kind.ERROR, r.lines.last().kind)
    }

    @Test
    fun ledsShowsStatus() {
        val r = runner.run("leds", apps)
        assertEquals(listOf("> leds", "always on   off", "brightness  10", "'leds settings' edits"), texts(r))
    }

    @Test
    fun ledsSettingsOpensTheLedApp() {
        runner.run("leds settings", apps)
        assertEquals(listOf("led settings"), actions.calls)
    }

    @Test
    fun badgesOffOpensNotificationAccess() {
        val r = runner.run("badges", apps)
        assertEquals(listOf("badge settings"), actions.calls)
        assertEquals(listOf("> badges", "badges: allow", "notification access", "for this launcher"), texts(r))
    }

    @Test
    fun badgesOnSaysSo() {
        actions.badges = true
        assertEquals("badges: on", texts(runner.run("badges", apps))[1])
        assertEquals(emptyList(), actions.calls)
        runner.run("badges settings", apps)
        assertEquals(listOf("badge settings"), actions.calls)
    }

    @Test
    fun badgesOnAPhoneWithout() {
        actions.badges = null
        assertEquals("badges: not on phone", texts(runner.run("badges", apps)).last())
    }

    @Test
    fun ledsOnAPhoneWithoutThem() {
        actions.leds = null
        assertEquals("leds: none on phone", texts(runner.run("leds", apps)).last())
        assertEquals("leds: none on phone", texts(runner.run("leds settings", apps)).last())
    }

    @Test
    fun timerStartsInTheClockApp() {
        val r = runner.run("timer 1h30m pasta", apps)
        assertEquals(listOf("timer 5400 pasta"), actions.calls)
        assertEquals("timer: 1h 30m (pasta)", texts(r).last())
    }

    @Test
    fun timerWithoutTimeShowsTimers() {
        runner.run("timer", apps)
        assertEquals(listOf("show timers"), actions.calls)
    }

    @Test
    fun timerWithoutAClockApp() {
        actions.hasClock = false
        assertEquals("timer: no clock app", texts(runner.run("timer 5m", apps)).last())
    }

    @Test
    fun formatsDurations() {
        assertEquals("45s", formatDuration(45))
        assertEquals("1m 30s", formatDuration(90))
        assertEquals("2h", formatDuration(7200))
    }

    @Test
    fun stopwatchStartLapStopReset() {
        assertEquals("sw: 0:00.0 (sw start)", texts(runner.run("sw", apps)).last())
        assertEquals("sw: started", texts(runner.run("sw start", apps)).last())
        now = 61_500
        assertEquals("  lap 1  1:01.5", texts(runner.run("sw lap", apps)).last())
        now = 90_000
        assertEquals("sw: 1:30.0", texts(runner.run("stopwatch stop", apps)).last())
        now = 500_000
        assertEquals(listOf("> sw", "sw: 1:30.0 stopped", "  lap 1  1:01.5"), texts(runner.run("sw", apps)))
        assertEquals("sw: reset", texts(runner.run("sw reset", apps)).last())
        assertTrue(runner.stopwatch.isReset)
    }

    @Test
    fun stopwatchMisuse() {
        assertEquals("sw: not running", texts(runner.run("sw lap", apps)).last())
        assertEquals("sw: not running", texts(runner.run("sw stop", apps)).last())
        runner.run("sw start", apps)
        assertEquals("sw: already running", texts(runner.run("sw start", apps)).last())
        assertEquals(listOf("usage: sw [start|stop|", "  lap|reset]"), texts(runner.run("sw fast", apps)).drop(1))
    }

    @Test
    fun alarmShowsTheNextOne() {
        assertEquals(listOf("> alarm", "next: 6:30 AM Thu", "'alarm list' for all"), texts(runner.run("alarm", apps)))
        actions.next = null
        assertEquals("alarm: none set", texts(runner.run("alarm", apps))[1])
    }

    @Test
    fun alarmSetsWithDaysAndLabel() {
        val r = runner.run("alarm 6:30am weekdays Work out", apps)
        val days = java.time.DayOfWeek.entries.take(5).toSet()
        assertEquals(listOf("set ${AlarmSpec(6, 30, days, "Work out")}"), actions.calls)
        assertEquals(listOf("alarm: 6:30 AM", "  weekdays (Work out)"), texts(r).takeLast(2))
    }

    @Test
    fun alarmOnceByDefault() {
        assertEquals("alarm: 9:00 PM once", texts(runner.run("alarm 9pm", apps)).last())
    }

    @Test
    fun alarmListOffSnoozeHelp() {
        runner.run("alarm list", apps)
        runner.run("alarm off", apps)
        runner.run("alarm off 7am", apps)
        runner.run("alarm snooze", apps)
        assertEquals(listOf("show alarms", "off ${AlarmTarget.Next}", "off ${AlarmTarget.At(7, 0)}", "snooze"), actions.calls)
        assertEquals(listOf("> alarm help") + AlarmParser.HELP, texts(runner.run("alarm help", apps)))
        AlarmParser.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }

    @Test
    fun alarmWithoutAClockApp() {
        actions.hasClock = false
        assertEquals("alarm: no clock app", texts(runner.run("alarm 7am", apps)).last())
    }

    @Test
    fun weatherCommand() {
        assertEquals("weather: loading", texts(runner.run("weather", apps)).last())
        actions.weatherProblem = "weather: offline"
        assertEquals("weather: offline", texts(runner.run("weather", apps)).last())
        actions.weatherProblem = null
        actions.weather = Weather(34.0, 62, 2, true, 8.0, 45.0, 40, 0.02, PrecipType.RAIN, Units.IMPERIAL, java.time.LocalDateTime.of(2026, 12, 9, 23, 5))
        val r = runner.run("weather", apps)
        assertEquals("now      34°F", texts(r)[1])
        runner.run("weather refresh", apps)
        assertEquals(listOf("refresh weather"), actions.calls)
        assertEquals(listOf("usage: weather", "  [refresh]"), texts(runner.run("weather tomorrow", apps)).drop(1))
    }

    @Test
    fun clearAsksToWipeTheLog() {
        val r = runner.run("clear", apps)
        assertTrue(r.clear)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun calcWorksOutSumsAndRemembersAns() {
        assertEquals(listOf("> calc 2+3*4", "= 14"), texts(runner.run("calc 2+3*4", apps)))
        assertEquals(listOf("> ans*2", "= 28"), texts(runner.run("ans*2", apps)))
        assertEquals(listOf("> = ans+2", "= 30"), texts(runner.run("= ans+2", apps)))
        assertEquals(listOf("> 100/8", "= 12.5"), texts(runner.run("100/8", apps)))
        val bad = runner.run("calc 1/0", apps)
        assertEquals(OutputLine("calc: divide by zero", OutputLine.Kind.ERROR), bad.lines[1])
        assertEquals(listOf("> calc help") + Calc.HELP, texts(runner.run("calc help", apps)))
        assertTrue(actions.calls.isEmpty())
        // `calc` alone still opens the Calculator app.
        runner.run("calc", apps)
        assertEquals(listOf("launch Calculator"), actions.calls)
    }

    @Test
    fun bareSumsAreCalcButAppNamesStaySearches() {
        assertIs<Command.Calc>(CommandParser.parse("12*4"))
        assertEquals(Command.Search("2048"), CommandParser.parse("2048"))
        assertEquals("", CommandParser.filterText("3+4"))
        assertEquals("= 7", runner.calcPreview("3+4"))
        assertEquals("= 7", runner.calcPreview("calc 3+4"))
        assertEquals(null, runner.calcPreview("3+"))
        assertEquals(null, runner.calcPreview("camera"))
    }

    @Test
    fun helpPrintsEveryLineAndFitsTheScreen() {
        val r = runner.run("help", apps)
        assertEquals(listOf("> help") + CommandRunner.HELP, texts(r))
        CommandRunner.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }

    @Test
    fun tapWithCommandTypedRunsItOnTheTappedApp() {
        val r = runner.runOnTap("rm ", apps[2])
        assertEquals(listOf("uninstall Camera"), actions.calls)
        assertEquals("> rm Camera", texts(r)[0])
    }

    @Test
    fun hackStartsTheJokeScreenAndTouchesNothing() {
        val r = runner.run("hack nasa", apps)
        assertEquals(listOf("> hack nasa", "hack: just kidding :)"), texts(r))
        val script = r.hack
        assertTrue(script != null && script.first().text == "target: nasa")
        assertTrue(actions.calls.isEmpty())
    }

    @Test
    fun otherCommandsStartNoHack() {
        assertEquals(null, runner.run("help", apps).hack)
    }

    @Test
    fun scopeOpensAudioScope() {
        assertEquals(Command.Scope, CommandParser.parse(" Scope "))
        assertEquals(Command.Search("scope x"), CommandParser.parse("scope x"))
        assertEquals(listOf("> scope"), texts(runner.run("scope", apps)))
        assertEquals(listOf("scope"), actions.calls)
        actions.hasScope = false
        assertEquals("scope: not available", texts(runner.run("scope", apps)).last())
    }

    @Test
    fun sensorsOpensSensorViewer() {
        assertEquals(Command.Sensors(null), CommandParser.parse("sensors"))
        assertEquals(Command.Sensors(SensorSection.LEVEL), CommandParser.parse("sensors level"))
        assertEquals(Command.Sensors(SensorSection.MAG), CommandParser.parse("sensors compass"))
        assertEquals(Command.Sensors(SensorSection.ENV), CommandParser.parse("sensors baro"))
        assertEquals(Command.Search("sensor"), CommandParser.parse("sensor"))
        assertEquals(listOf("> sensors"), texts(runner.run("sensors", apps)))
        assertEquals(listOf("> sensors imu"), texts(runner.run("sensors imu", apps)))
        assertEquals(listOf("sensors null", "sensors MOTION"), actions.calls)
        assertEquals(listOf("usage: sensors", "  [lvl|imu|mag|env]"), texts(runner.run("sensors gps", apps)).drop(1))
        actions.hasSensors = false
        assertEquals("sensors: not available", texts(runner.run("sensors", apps)).last())
    }

    @Test
    fun blescanOpensBleScanner() {
        assertEquals(listOf("> blescan"), texts(runner.run("blescan", apps)))
        assertEquals(listOf("> blescan trackers"), texts(runner.run("blescan trackers", apps)))
        assertEquals(listOf("ble false", "ble true"), actions.calls)
        assertEquals(listOf("usage: blescan", "  [trackers]"), texts(runner.run("blescan wifi", apps)).drop(1))
        actions.hasBle = false
        assertEquals("blescan: not available", texts(runner.run("blescan", apps)).last())
    }

    @Test
    fun sigviewOpensSignalViewer() {
        assertEquals(listOf("> sigview"), texts(runner.run("sigview", apps)))
        assertEquals(listOf("> sigview bt"), texts(runner.run("sigview bt", apps)))
        assertEquals(listOf("signal null", "signal BLUETOOTH"), actions.calls)
        assertEquals(listOf("usage: sigview", "  [cell|gps|wifi|bt]"), texts(runner.run("sigview am", apps)).drop(1))
        actions.hasSignal = false
        assertEquals("sigview: not available", texts(runner.run("sigview", apps)).last())
    }

    @Test
    fun nfcviewOpensNfcReader() {
        assertEquals(listOf("> nfcview"), texts(runner.run("nfcview", apps)))
        assertEquals(listOf("nfc"), actions.calls)
        actions.hasNfc = false
        assertEquals("nfcview: not available", texts(runner.run("nfcview", apps)).last())
    }

    @Test
    fun sysmonOpensSystemMonitor() {
        assertEquals(Command.SysMon(SysSection.BATT), CommandParser.parse("SYSMON battery"))
        assertEquals(listOf("> sysmon"), texts(runner.run("sysmon", apps)))
        assertEquals(listOf("> sysmon cpu"), texts(runner.run("sysmon cpu", apps)))
        assertEquals(listOf("sysmon null", "sysmon CPU"), actions.calls)
        assertEquals(listOf("usage: sysmon [cpu|", "  mem|disk|temp|batt]"), texts(runner.run("sysmon gpu", apps)).drop(1))
        assertEquals(Command.Search("top"), CommandParser.parse("top"))
        actions.hasSysMon = false
        assertEquals("sysmon: not available", texts(runner.run("sysmon", apps)).last())
    }

    @Test
    fun tapWithoutCommandOpensTheApp() {
        runner.runOnTap("cam", apps[2])
        assertEquals(listOf("launch Camera"), actions.calls)
    }
}

class IconCommandTest {
    private val actions = FakeActions()
    private val runner = CommandRunner(actions) { 0L }
    private fun texts(input: String) = runner.run(input, apps).lines.map { it.text }

    @Test
    fun parsesHideShowAndAliases() {
        assertEquals(Command.Icon(IconAction.List), CommandParser.parse("icon"))
        assertEquals(Command.Icon(IconAction.List), CommandParser.parse("icons"))
        assertEquals(Command.Icon(IconAction.Set(true, listOf("alarm_clock"))), CommandParser.parse("icon hide alarm"))
        assertEquals(Command.Icon(IconAction.Set(false, listOf("wifi", "bluetooth"))), CommandParser.parse("ICON show wifi, bt"))
        assertEquals(Command.Icon(IconAction.Set(true, listOf("ime"))), CommandParser.parse("icon hide ime"))
        assertEquals(Command.Icon(IconAction.Reset), CommandParser.parse("icon reset"))
        assertIs<Command.Usage>(CommandParser.parse("icon hide"))
        assertIs<Command.Usage>(CommandParser.parse("icon blue"))
    }

    @Test
    fun listsHiddenIcons() {
        assertEquals(listOf("> icon", "hidden:", "  headset", "  rotate", "'icon help' for more"), texts("icon"))
        actions.hiddenIcons = emptySet()
        assertEquals("icon: none hidden", texts("icon")[1])
    }

    @Test
    fun hideAndShowEditTheList() {
        assertEquals(listOf("> icon hide alarm", "icon: hid alarm_clock"), texts("icon hide alarm"))
        assertEquals(setOf("rotate", "headset", "alarm_clock"), actions.hiddenIcons)
        texts("icon show rotate headset")
        assertEquals(setOf("alarm_clock"), actions.hiddenIcons)
        texts("icon reset")
        assertEquals(StatusIcons.DEFAULT_HIDDEN, actions.hiddenIcons)
    }

    @Test
    fun hidingWhenTheListIsUnknownStartsFromTheDefault() {
        actions.hiddenIcons = null
        texts("icon hide wifi")
        assertEquals(setOf("rotate", "headset", "wifi"), actions.hiddenIcons)
    }

    @Test
    fun withoutTheGrantItPrintsTheAdbCommand() {
        actions.canWriteIcons = false
        val lines = texts("icon hide wifi")
        assertEquals(listOf("adb shell pm grant", "dev.textterminal.", "launcher", "android.permission.", "WRITE_SECURE_SETTINGS"), lines.takeLast(5))
        lines.forEach { assertTrue(it.length <= PromptText.WIDTH, "too wide: $it") }
        assertEquals(setOf("rotate", "headset"), actions.hiddenIcons)
    }

    @Test
    fun settingValueRoundTrips() {
        assertEquals(StatusIcons.DEFAULT_HIDDEN, StatusIcons.parse(null))
        assertEquals(emptySet(), StatusIcons.parse(""))
        assertEquals(setOf("wifi", "zen"), StatusIcons.parse(" zen,wifi,,"))
        assertEquals("wifi,zen", StatusIcons.format(setOf("zen", "wifi")))
    }

    @Test
    fun helpAndNamesFitTheScreen() {
        (StatusIcons.HELP + StatusIcons.wrap(StatusIcons.KNOWN)).forEach { assertTrue(it.length <= 22, "too wide: $it") }
        assertEquals(StatusIcons.KNOWN, StatusIcons.wrap(StatusIcons.KNOWN).flatMap { it.split(' ') })
    }
}
