package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Everything printed above the prompt must fit the Jelly Star's home screen. */
class PromptTextTest {
    @Test
    fun shortLinesAreLeftAlone() {
        assertEquals(listOf("volume: 40%"), PromptText.wrap("volume: 40%"))
    }

    @Test
    fun wrapsAtSpacesAndIndentsTheRest() {
        assertEquals(listOf("alarm: 6:30 AM", "  weekdays (Work out)"), PromptText.wrap("alarm: 6:30 AM weekdays (Work out)"))
    }

    @Test
    fun breaksLongOptionListsAfterABar() {
        assertEquals(listOf("usage: nettools [ip|", "  ping|trace|dns|lan]", "  [host]"), PromptText.wrap("usage: nettools [ip|ping|trace|dns|lan] [host]"))
    }

    @Test
    fun keepsALeadingIndent() {
        assertEquals(listOf("  Calculator, Camera,", "    Calendar, Clock, …"), PromptText.wrap("  Calculator, Camera, Calendar, Clock, …"))
    }

    @Test
    fun cutsAWordWithNoBreakPoint() {
        val lines = PromptText.wrap("x".repeat(50))
        assertTrue(lines.all { it.length <= PromptText.WIDTH })
        assertEquals(50, lines.joinToString("") { it.trim() }.length)
    }

    @Test
    fun fitAddsAnEllipsis() {
        assertEquals("abcdefghijklmnopqrstu…", PromptText.fit("abcdefghijklmnopqrstuvwxyz"))
    }

    private class Fake(val ok: Boolean) : LauncherActions {
        override fun launch(app: AppEntry) {}
        override fun uninstall(app: AppEntry) {}
        override fun showInfo(app: AppEntry) {}
        override fun openSettings() {}
        override fun setFlashlight(on: Boolean?): Boolean? = if (ok) true else null
        override fun volumePercent() = 100
        override fun setVolumePercent(percent: Int) {}
        override fun brightnessPercent() = 100
        override fun setBrightnessPercent(percent: Int) = if (ok) Outcome.DONE else Outcome.NEEDS_PERMISSION
        override fun setRinger(mode: RingerMode) = if (ok) Outcome.DONE else Outcome.NEEDS_PERMISSION
        override fun ledStatus() = if (ok) listOf("always on" to "off", "brightness" to "10", "notification" to "rainbow") else null
        override fun openLedSettings() = ok
        override fun startTimer(seconds: Int, label: String?) = ok
        override fun showTimers() = ok
        override fun nextAlarm() = if (ok) java.time.LocalDateTime.of(2026, 12, 10, 6, 30) else null
        override fun setAlarm(spec: AlarmSpec) = ok
        override fun showAlarms() = ok
        override fun dismissAlarm(target: AlarmTarget) = ok
        override fun snoozeAlarm() = ok
        override fun weatherProblem(): String? = if (ok) null else "weather: location not allowed"
        override fun findInStore(query: String?) = ok
        override fun irInfo() = if (ok) IrInfo(listOf(30000..60000)) else null
        override fun transmitIr(signal: IrSignal) = ok
        override fun hiddenStatusIcons(): Set<String>? = if (ok) setOf("alarm_clock", "volume") else null
        override fun setHiddenStatusIcons(slots: Set<String>?) = ok
        override fun playGame(game: TermuxGame) = if (ok) GameLaunch.STARTED else GameLaunch.NEEDS_PERMISSION
        override fun appVersion() = "1.0.0"
        override fun lastCrash() = if (ok) CrashReportTest.SAMPLE else null
    }

    @Test
    fun everyCommandsOutputFits() {
        val apps = listOf("Calculator", "Camera", "Calendar", "Clock", "Contacts", "Chrome", "Maps", "Phone", "Google Play Store").map { AppEntry(it, "p.$it", "Main", removable = it != "Phone") }
        val inputs = listOf(
            "zzzz", "rm", "rm zz", "rm c", "rm camera", "rm phone", "info", "open", "add", "add signal", "settings",
            "flashlight", "flashlight x", "torch x", "volume", "volume 40", "volume loud", "brightness", "brightness 40", "brightness x",
            "silence", "silence x", "mute x", "vibrate", "vibrate x", "leds", "leds settings", "leds x", "timer", "timer 5m tea", "timer 1h30m long label here", "timer x", "timer 99h",
            "alarm", "alarm help", "alarm list", "alarm 6:30am weekdays gym", "alarm off", "alarm off 7am", "alarm x", "alarm snooze", "alarm 7am",
            "weather", "weather refresh", "weather x", "sw", "sw start", "sw stop", "sw lap", "sw reset", "sw x", "stopwatch x",
            "wallpaper", "wallpaper plain", "wallpaper x", "hack", "sigview", "sigview x", "nfcview", "nfcview x", "sysmon", "sysmon x",
            "scope", "sensors", "sensors x", "blescan", "blescan x", "nettools", "nettools x", "nettools ip 1.1.1.1", "sky", "sky x",
            "ir", "ir help", "ir x", "ir tv", "ir tv power", "ir tv zz", "ir show tv", "ir heli", "ir add", "ir add tv power nec 04 08", "ir add tv power zz", "ir rm tv", "ir rm foo", "ir rm", "ir show",
            "icon", "icon help", "icon names", "icon reset", "icon hide alarm", "icon show wifi", "icon x", "icon hide",
            "games", "games x", "play", "play x", "play nethack", "play moon-buggy", "nethack", "zork", "crawl",
            "about", "crash", "crash clear", "crash x",
            "help", "clear",
        )
        val bad = mutableListOf<String>()
        for (ok in listOf(true, false)) {
            val r = CommandRunner(Fake(ok)) { 1000L }
            bad += r.run("sw", apps).lines.filter { it.text.length > PromptText.WIDTH }.map { "[sw] ${it.text}" }
            r.run("sw start", apps)
            for (i in inputs) {
                val res = r.run(i, apps)
                res.lines.filter { it.kind != OutputLine.Kind.ECHO && it.text.length > PromptText.WIDTH }.forEach { bad += "[$i] ${it.text}" }
            }
        }
        assertEquals(emptyList(), bad)
    }
}
