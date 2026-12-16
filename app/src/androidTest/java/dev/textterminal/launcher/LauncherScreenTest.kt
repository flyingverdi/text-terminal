package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.AlarmSpec
import dev.textterminal.core.AlarmTarget
import dev.textterminal.core.AppEntry
import dev.textterminal.core.CommandRunner
import dev.textterminal.core.IrInfo
import dev.textterminal.core.IrRemotes
import dev.textterminal.core.IrSignal
import dev.textterminal.core.Outcome
import dev.textterminal.core.PrecipType
import dev.textterminal.core.Units
import dev.textterminal.core.Weather
import dev.textterminal.core.WeatherFormat
import dev.textterminal.core.RingerMode
import dev.textterminal.launcher.ui.HackTags
import dev.textterminal.launcher.ui.HeliTags
import dev.textterminal.launcher.ui.IrTags
import dev.textterminal.launcher.ui.LauncherRoute
import dev.textterminal.launcher.ui.LauncherScreen
import dev.textterminal.launcher.ui.Tags
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records what the launcher asked Android to do, instead of doing it. */
private class FakeAppSource(private val apps: List<AppEntry>) : AppSource {
    val calls = mutableListOf<String>()
    override fun load() = apps
    override fun watch(onChange: () -> Unit): () -> Unit = {}
    override fun launch(app: AppEntry) { calls += "launch ${app.label}" }
    override fun uninstall(app: AppEntry) { calls += "uninstall ${app.label}" }
    override fun showInfo(app: AppEntry) { calls += "info ${app.label}" }
    override fun openSettings() { calls += "settings" }
    override fun setFlashlight(on: Boolean?): Boolean? { calls += "flashlight $on"; return on ?: true }
    override fun volumePercent() = 50
    override fun setVolumePercent(percent: Int) { calls += "volume $percent" }
    override fun brightnessPercent() = 50
    override fun setBrightnessPercent(percent: Int): Outcome { calls += "brightness $percent"; return Outcome.DONE }
    override fun setRinger(mode: RingerMode): Outcome { calls += "ringer $mode"; return Outcome.DONE }
    override fun ledStatus() = listOf("always on" to "off")
    override fun openLedSettings(): Boolean { calls += "led settings"; return true }
    override fun startTimer(seconds: Int, label: String?): Boolean { calls += "timer $seconds"; return true }
    override fun showTimers(): Boolean { calls += "show timers"; return true }
    override fun nextAlarm(): java.time.LocalDateTime? = null
    override fun setAlarm(spec: AlarmSpec): Boolean { calls += "alarm ${spec.hour}:${spec.minute}"; return true }
    override fun showAlarms(): Boolean { calls += "show alarms"; return true }
    override fun dismissAlarm(target: AlarmTarget): Boolean { calls += "alarm off"; return true }
    override fun snoozeAlarm(): Boolean { calls += "snooze"; return true }
    override fun irInfo() = IrInfo(listOf(30_000..60_000))
    override fun transmitIr(signal: IrSignal): Boolean { calls += "ir ${signal.frequencyHz}"; return true }
    var savedIr: IrRemotes? = null
    override fun saveIrRemotes(remotes: IrRemotes) { savedIr = remotes }
}

private class FakeWeatherSource(var allowed: Boolean, var result: Weather?) : WeatherSource {
    var fetches = 0
    override fun hasLocationPermission() = allowed
    override fun cached(): Weather? = null
    override suspend fun fetch(): Weather {
        fetches++
        return result ?: throw WeatherException("weather: offline")
    }
}

private val sampleWeather = Weather(34.0, 62, 2, true, 8.0, 45.0, 40, 0.02, PrecipType.RAIN, Units.IMPERIAL, LocalDateTime.of(2026, 12, 9, 23, 5), feelsLike = 29.0, uvIndex = 0.4, aqi = 42)

@RunWith(AndroidJUnit4::class)
class LauncherScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val source = FakeAppSource(
        listOf("Bandcamp", "Calculator", "Camera", "Maps").map { AppEntry(it, "p.$it", "Main") } +
            AppEntry("Phone", "p.Phone", "Main", removable = false),
    )

    private fun show(weather: WeatherSource? = null, lingerMs: Long = 60_000): LauncherViewModel {
        val viewModel = LauncherViewModel(source, io = Dispatchers.Unconfined, weatherSource = weather, lingerMs = { lingerMs })
        rule.setContent {
            TerminalTheme {
                LauncherRoute(viewModel, now = LocalDateTime.of(2026, 12, 9, 23, 7), onLongPress = {})
            }
        }
        rule.waitForIdle()
        return viewModel
    }

    private fun type(text: String) = rule.onNodeWithTag(Tags.SEARCH).performTextInput(text)
    private fun enter() = rule.onNodeWithTag(Tags.SEARCH).performImeAction()

    @Test
    fun showsClockAndDate() {
        show()
        rule.onNodeWithTag(Tags.CLOCK).assertIsDisplayed()
        rule.onNodeWithText("[11:07 PM] 12/09/2026").assertIsDisplayed()
    }

    @Test
    fun promptShowsABlockCursor() {
        show()
        rule.onNodeWithTag(Tags.CURSOR, useUnmergedTree = true).assertExists()
    }

    @Test
    fun showsAppCount() {
        show()
        rule.onNodeWithText("# 5 apps").assertIsDisplayed()
    }

    @Test
    fun notificationCountsShowOnlyWhereThereAreSome() {
        val apps = listOf("Maps", "Messages", "Phone").map { AppEntry(it, "p.$it", "Main") }
        rule.setContent {
            TerminalTheme {
                LauncherScreen(
                    apps = apps,
                    query = "",
                    output = emptyList(),
                    now = LocalDateTime.of(2026, 12, 9, 23, 7),
                    onQueryChange = {},
                    onSubmit = {},
                    onAppTap = {},
                    onLongPress = {},
                    badges = mapOf("p.Messages" to 3, "p.Phone" to 150),
                )
            }
        }
        rule.onNodeWithTag(Tags.badge(apps[1]), useUnmergedTree = true).assertTextEquals("3")
        rule.onNodeWithTag(Tags.badge(apps[2]), useUnmergedTree = true).assertTextEquals("99+")
        rule.onNodeWithTag(Tags.badge(apps[0]), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun listsEveryApp() {
        show()
        listOf("Bandcamp", "Calculator", "Camera", "Maps", "Phone").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun tappingAnAppLaunchesIt() {
        show()
        rule.onNodeWithText("Maps").performClick()
        assertEquals(listOf("launch Maps"), source.calls)
    }

    @Test
    fun typingFiltersAndEnterLaunchesTheTopMatch() {
        show()
        type("calc")
        rule.onNodeWithText("Camera").assertDoesNotExist()
        enter()
        assertEquals(listOf("launch Calculator"), source.calls)
    }

    @Test
    fun noMatchShowsAMessage() {
        show()
        type("xyz")
        rule.onNodeWithText("# no match for 'xyz'").assertIsDisplayed()
    }

    @Test
    fun rmFiltersTheListByItsTarget() {
        show()
        type("rm map")
        rule.onNodeWithText("Maps").assertIsDisplayed()
        rule.onNodeWithText("Camera").assertDoesNotExist()
    }

    @Test
    fun rmUninstallsAndReports() {
        show()
        type("rm calc")
        enter()
        assertEquals(listOf("uninstall Calculator"), source.calls)
        rule.onNodeWithText("rm: removing").assertIsDisplayed()
    }

    @Test
    fun rmWithSeveralMatchesDoesNothingAndExplains() {
        show()
        type("rm cam")
        enter()
        assertEquals(emptyList<String>(), source.calls)
        rule.onNodeWithText("rm: 2 apps match").assertIsDisplayed()
    }

    @Test
    fun rmThenTapRemovesTheTappedApp() {
        show()
        type("rm ")
        rule.onNodeWithText("Camera").performClick()
        assertEquals(listOf("uninstall Camera"), source.calls)
    }

    @Test
    fun rmRefusesSystemApps() {
        show()
        type("rm phone")
        enter()
        assertEquals(emptyList<String>(), source.calls)
        rule.onNodeWithText("rm: can't, system app").assertIsDisplayed()
    }

    @Test
    fun phoneCommandsReachTheSource() {
        show()
        listOf("flashlight on", "volume 40", "brightness 20", "vibrate on", "timer 5m", "alarm 7am").forEach {
            type(it)
            enter()
        }
        assertEquals(listOf("flashlight true", "volume 40", "brightness 20", "ringer VIBRATE", "timer 300", "alarm 7:0"), source.calls)
        rule.onNodeWithText("alarm: 7:00 AM once").assertIsDisplayed()
    }

    @Test
    fun hackPlaysFullScreenAndTapCloses() {
        show()
        type("hack nasa")
        enter()
        rule.onNodeWithTag(HackTags.SCREEN).assertIsDisplayed()
        rule.mainClock.advanceTimeBy(30_000)
        rule.onNodeWithText("ACCESS GRANTED").assertIsDisplayed()
        rule.onNodeWithTag(HackTags.SCREEN).performClick()
        rule.onNodeWithTag(HackTags.SCREEN).assertDoesNotExist()
        rule.onNodeWithText("hack: just kidding :)").assertIsDisplayed()
        assertEquals(emptyList<String>(), source.calls)
    }

    @Test
    fun tappingHackWhilePlayingSkipsToTheEnd() {
        show()
        type("hack")
        enter()
        rule.onNodeWithTag(HackTags.SCREEN).performClick()
        rule.onNodeWithText("ACCESS GRANTED").assertIsDisplayed()
        rule.onNodeWithTag(HackTags.SCREEN).performClick()
        rule.onNodeWithTag(HackTags.SCREEN).assertDoesNotExist()
    }

    @Test
    fun irRemoteOpensFullScreenAndSendsOnTap() {
        show()
        type("ir lg")
        enter()
        rule.onNodeWithTag(IrTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("ir: lg").assertIsDisplayed()
        rule.onNodeWithTag(IrTags.button("vol+")).performClick()
        rule.onNodeWithTag(IrTags.STATUS).assertTextEquals("ir: lg vol+")
        assertEquals(listOf("ir 38000"), source.calls)
        rule.onNodeWithTag(IrTags.EXIT).performClick()
        rule.onNodeWithTag(IrTags.SCREEN).assertDoesNotExist()
    }

    @Test
    fun irRemoteAppEntryRunsIrAndLeavesItTyped() {
        val viewModel = show()
        type("cam")
        rule.runOnIdle { viewModel.openIrRemote() }
        rule.waitForIdle()
        assertEquals("> ir", viewModel.output.value.first().text)
        assertEquals("ir ", viewModel.query.value)
        assertTrue(source.calls.isEmpty())
    }

    @Test
    fun heliStreamsFramesWhileShowing() {
        show()
        type("ir heli")
        enter()
        rule.onNodeWithTag(HeliTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("thr   0 yaw  63").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(1_000)
        val sent = source.calls.count { it == "ir 38000" }
        assert(sent >= 5) { "only $sent frames in a second" }

        // Touching the top of the throttle bar sets full throttle, and it stays there.
        rule.onNodeWithTag(HeliTags.THROTTLE).performTouchInput { down(Offset(centerX, 1f)); up() }
        rule.onNodeWithText("thr 127", substring = true).assertIsDisplayed()
        rule.onNodeWithTag(HeliTags.CUT).performClick()
        rule.onNodeWithText("thr   0", substring = true).assertIsDisplayed()

        // The steering pad springs back to centre when let go.
        rule.onNodeWithTag(HeliTags.STICK).performTouchInput { down(Offset(1f, centerY)); up() }
        rule.onNodeWithText("yaw  63", substring = true).assertIsDisplayed()

        rule.onNodeWithTag(HeliTags.EXIT).performClick()
        rule.onNodeWithTag(HeliTags.SCREEN).assertDoesNotExist()
        val after = source.calls.size
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(after, source.calls.size)
    }

    @Test
    fun irAddSavesTheRemote() {
        show()
        type("ir add tv power samsung32 07 02")
        enter()
        rule.onNodeWithText("ir: saved tv power").assertIsDisplayed()
        assertEquals(listOf("tv"), source.savedIr?.saved?.map { it.name })
        type("ir tv power")
        enter()
        assertEquals(listOf("ir 38000"), source.calls)
    }

    @Test
    fun stopwatchShowsALiveLineUntilReset() {
        show()
        rule.onNodeWithTag(Tags.STOPWATCH).assertDoesNotExist()
        type("sw start")
        enter()
        rule.onNodeWithTag(Tags.STOPWATCH).assertIsDisplayed()
        type("sw reset")
        enter()
        rule.onNodeWithTag(Tags.STOPWATCH).assertDoesNotExist()
    }

    @Test
    fun weatherShowsThreeLinesAtTheTopOfTheList() {
        show(FakeWeatherSource(allowed = true, result = sampleWeather))
        rule.waitForIdle()
        val inList = hasAnyAncestor(hasTestTag(Tags.APP_LIST))
        rule.onNode(hasText(WeatherFormat.line1(sampleWeather)) and inList).assertIsDisplayed()
        rule.onNode(hasText(WeatherFormat.line2(sampleWeather)) and inList).assertIsDisplayed()
        rule.onNode(hasText("feels 29°F uv0 aqi42") and inList).assertIsDisplayed()
    }

    @Test
    fun appCountScrollsWithTheList() {
        show()
        rule.onNode(hasText("# 5 apps") and hasAnyAncestor(hasTestTag(Tags.APP_LIST))).assertIsDisplayed()
    }

    @Test
    fun weatherAsksForLocationWhenNotAllowed() {
        val fake = FakeWeatherSource(allowed = false, result = sampleWeather)
        show(fake)
        rule.onNodeWithText("weather: tap to allow").assertIsDisplayed()
        assertEquals(0, fake.fetches)
    }

    @Test
    fun weatherShowsWhyItFailed() {
        show(FakeWeatherSource(allowed = true, result = null))
        rule.waitForIdle()
        rule.onNodeWithText("weather: offline").assertIsDisplayed()
    }

    @Test
    fun noWeatherLinesWhenWeatherIsOff() {
        show()
        rule.onNodeWithTag(Tags.WEATHER).assertDoesNotExist()
    }

    @Test
    fun helpPrintsCommandsAndClearRemovesThem() {
        show()
        type("help")
        enter()
        // The log keeps its newest line in view; the full text is checked in core's unit tests.
        rule.onNodeWithText(CommandRunner.HELP.last()).assertIsDisplayed()
        type("clear")
        enter()
        rule.onNodeWithTag(Tags.OUTPUT).assertDoesNotExist()
    }

    @Test
    fun eachCommandReplacesTheLastOutput() {
        show()
        type("help")
        enter()
        type("rm cam")
        enter()
        rule.onNodeWithText("rm: 2 apps match").assertIsDisplayed()
        rule.onNodeWithText(CommandRunner.HELP.last()).assertDoesNotExist()
    }

    @Test
    fun typingAgainDismissesAnError() {
        show()
        type("rm cam")
        enter()
        rule.onNodeWithText("rm: 2 apps match").assertIsDisplayed()
        type("c")
        rule.onNodeWithTag(Tags.OUTPUT).assertDoesNotExist()
    }

    @Test
    fun anErrorClearsItselfAfterAFewSeconds() {
        show(lingerMs = 300)
        type("rm cam")
        enter()
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(Tags.OUTPUT).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun helpClearsItselfToo() {
        show(lingerMs = 300)
        type("help")
        enter()
        rule.onNodeWithText(CommandRunner.HELP.last()).assertIsDisplayed()
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(Tags.OUTPUT).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun helpStaysWhileTyping() {
        show()
        type("help")
        enter()
        type("c")
        rule.onNodeWithText(CommandRunner.HELP.last()).assertIsDisplayed()
    }
}
