package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.AirportDb
import dev.textterminal.core.AtcInput
import dev.textterminal.core.AtcTab
import dev.textterminal.core.AtcTap
import dev.textterminal.core.AtcWeather
import dev.textterminal.core.Metar
import dev.textterminal.core.Observer
import dev.textterminal.launcher.ui.AtcScreen
import dev.textterminal.launcher.ui.AtcTags
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AtcScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val airports = listOfNotNull(
        AirportDb.parseLine(
            "KSFO\tSan Francisco International Airport\t37.6198\t-122.3748\t13\tL\tSFO\t" +
                "APP=128.325 ATIS=113.7 CLD=118.2 DEP=120.9 GND=121.8 TWR=120.5",
        ),
        AirportDb.parseLine("KOAK\tMetropolitan Oakland International Airport\t37.7213\t-122.2207\t9\tL\tOAK\tATIS=128.5 TWR=118.3"),
    )
    private val now = Instant.parse("2026-12-12T07:20:00Z")
    private val input = AtcInput(airports = airports, location = Observer(37.563, -122.3255))

    @Test
    fun tappingAnAirportPicksItAndShowsItsFrequencies() {
        val taps = mutableListOf<AtcTap>()

        rule.setContent {
            TerminalTheme {
                AtcScreen(input, now, onTap = { taps += it })
            }
        }
        rule.onNodeWithTag(AtcTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText(" KSFO 4.1nm NW TWR  120.500").assertIsDisplayed().performClick()
        assertEquals(listOf<AtcTap>(AtcTap.Select("KSFO")), taps)
        // The screen switched to freq; with nothing picked yet it says so.
        rule.onNodeWithText(" no airport picked").assertIsDisplayed()
    }

    @Test
    fun freqTabListensOnLiveAtc() {
        val taps = mutableListOf<AtcTap>()
        rule.setContent {
            TerminalTheme {
                AtcScreen(input.copy(selected = airports.first()), now, initialTab = AtcTab.FREQ, onTap = { taps += it })
            }
        }
        rule.onNodeWithText(" |   [ 120.500 ]  MHz     |").assertIsDisplayed()
        rule.onNodeWithText(" GND   121.800").performClick()
        rule.onNodeWithText(" > liveatc.net feeds").performClick()
        assertTrue(taps.last() == AtcTap.ListenWeb)
    }

    @Test
    fun wxTabShowsTheDecodedMetar() {
        val tabs = mutableListOf<AtcTab>()
        val weather = AtcWeather("KSFO", Metar.parse("KSFO 120656Z 29012G20KT 10SM FEW008 12/M01 A3002"), fetchedAt = now)
        rule.setContent {
            TerminalTheme {
                AtcScreen(input.copy(selected = airports.first(), weather = weather), now, onTab = { tabs += it })
            }
        }
        rule.onNodeWithTag(AtcTags.tab(AtcTab.WX)).performClick()
        rule.onNodeWithText(" [VFR]  0656z").assertIsDisplayed()
        rule.onNodeWithText(" wind   290° W 12kt g20").assertIsDisplayed()
        rule.waitForIdle()
        assertEquals(AtcTab.WX, tabs.last())
    }

    @Test
    fun asksForLocationWhenItIsMissing() {
        var taps = 0
        rule.setContent {
            TerminalTheme {
                AtcScreen(AtcInput(airports = airports, locationProblem = "allow location (tap)"), now, onTap = { taps++ })
            }
        }
        rule.onNodeWithText(" allow location (tap)").performClick()
        assertEquals(1, taps)
    }
}
