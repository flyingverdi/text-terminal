package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.ClockReading
import dev.textterminal.core.Observer
import dev.textterminal.core.SkyCalc
import dev.textterminal.core.SkyInput
import dev.textterminal.core.SkyLocation
import dev.textterminal.core.SkySection
import dev.textterminal.launcher.ui.SkyScreen
import dev.textterminal.launcher.ui.SkyTags
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SkyScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = ZonedDateTime.of(2024, 12, 21, 12, 0, 0, 0, ZoneId.of("America/New_York"))
    private val input = SkyInput(
        location = SkyLocation(Observer(40.7128, -74.0060), 4.0, fromGps = true),
        tleProblem = "iss: offline",
        clock = ClockReading(vsGpsMs = 84.0, fromGnssClock = true, vsNetworkMs = -1250.0),
    )
    private val report = SkyCalc.report(input, now.toInstant(), now.zone)

    @Test
    fun showsEverythingThenOneTab() {
        rule.setContent { TerminalTheme { SkyScreen(input, report, now) } }
        rule.onNodeWithTag(SkyTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText(" sunrise   7:16 AM  az 121").assertIsDisplayed()

        rule.onNodeWithTag(SkyTags.tab(SkySection.CLOCK)).performClick()
        rule.onNodeWithText(" utc      17:00:00").assertIsDisplayed()
        rule.onNodeWithText(" vs gps      84 ms  fast").assertIsDisplayed()
        rule.onNodeWithText(" sunrise   7:16 AM  az 121").assertDoesNotExist()
    }

    @Test
    fun showsThePlanetMapAndEvents() {
        rule.setContent { TerminalTheme { SkyScreen(input, report, now) } }
        // The tabs wrap onto two rows; events and clock are on the second.
        rule.onNodeWithTag(SkyTags.tab(SkySection.PLANETS)).performClick()
        rule.onNodeWithText("   +N--NE-E--SE-S--SW-W--NW-").assertIsDisplayed()
        rule.onNodeWithText(" mag: lower is brighter;").assertIsDisplayed()

        rule.onNodeWithTag(SkyTags.tab(SkySection.EVENTS)).performClick()
        rule.onNodeWithText("-- events ------------------").assertIsDisplayed()
        rule.onNodeWithText("   +N--NE-E--SE-S--SW-W--NW-").assertDoesNotExist()
    }

    @Test
    fun opensOnTheAskedSection() {
        rule.setContent { TerminalTheme { SkyScreen(input, report, now, initialSection = SkySection.ISS) } }
        rule.onNodeWithText(" iss: offline").assertIsDisplayed()
    }

    @Test
    fun asksForLocationWhenItIsMissing() {
        var taps = 0
        val none = SkyInput(locationProblem = "allow location (tap)")
        rule.setContent {
            TerminalTheme { SkyScreen(none, SkyCalc.report(none, now.toInstant(), now.zone), now, onProblemTap = { taps++ }) }
        }
        // Shown at the top and again in the sun section; either one asks.
        rule.onAllNodesWithText(" allow location (tap)")[0].performClick()
        rule.runOnIdle { assert(taps == 1) }
    }
}
