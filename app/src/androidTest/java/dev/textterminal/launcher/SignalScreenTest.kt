package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.BtDevice
import dev.textterminal.core.CellTower
import dev.textterminal.core.Constellation
import dev.textterminal.core.GnssFix
import dev.textterminal.core.LogStatus
import dev.textterminal.core.Satellite
import dev.textterminal.core.SignalPart
import dev.textterminal.core.SignalSection
import dev.textterminal.core.SignalSnapshot
import dev.textterminal.core.WifiNetwork
import dev.textterminal.launcher.ui.SignalScreen
import dev.textterminal.launcher.ui.SignalTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignalScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val snapshot = SignalSnapshot(
        cells = SignalPart(listOf(CellTower("LTE", true, "310-260", 1, 2L, 301, 66986, 66, -95, -10, 12.0, 3))),
        satellites = SignalPart(listOf(Satellite(Constellation.GPS, 12, 38.0, 45.0, 270.0, true, 1575.42e6))),
        fix = GnssFix(4.0, 1),
        wifi = SignalPart(listOf(WifiNetwork("home", "a", -48, 5180, connected = true))),
        bluetooth = SignalPart(problem = "bluetooth is off"),
    )

    @Test
    fun showsEveryRadioThenOneTab() {
        rule.setContent { TerminalTheme { SignalScreen(snapshot) } }
        rule.onNodeWithTag(SignalTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("*LTE  b66 pci301 ch66986").assertIsDisplayed()
        // Further down the list since the channel map and sky plot went in.
        rule.onNodeWithTag(SignalTags.LIST).performScrollToNode(hasText("*home             -48  36 5G"))
        rule.onNodeWithText("*home             -48  36 5G").assertIsDisplayed()

        rule.onNodeWithTag(SignalTags.tab(SignalSection.WIFI)).performClick()
        rule.onNodeWithText("*home             -48  36 5G").assertIsDisplayed()
        rule.onNodeWithText("*LTE  b66 pci301 ch66986").assertDoesNotExist()
    }

    @Test
    fun opensOnTheAskedSection() {
        rule.setContent { TerminalTheme { SignalScreen(snapshot, initialSection = SignalSection.GNSS) } }
        rule.onNodeWithText("  fix ±4m now").assertIsDisplayed()
        rule.onNodeWithText("         ....N....").assertIsDisplayed() // top of the sky plot
        rule.onNodeWithTag(SignalTags.LIST).performScrollToNode(hasText("  GPS    1    1  38  38"))
        rule.onNodeWithText("  GPS    1    1  38  38").assertIsDisplayed()
        rule.onNodeWithTag(SignalTags.LIST).performScrollToNode(hasText("*GPS  12 L1  45 270  38 ##"))
        rule.onNodeWithText("*GPS  12 L1  45 270  38 ##").assertIsDisplayed()
        rule.onNodeWithText("*LTE  b66 pci301 ch66986").assertDoesNotExist()
    }

    @Test
    fun tappingAProblemLineAsksAgain() {
        var taps = 0
        rule.setContent { TerminalTheme { SignalScreen(snapshot, SignalSection.BLUETOOTH, onProblemTap = { taps++ }) } }
        rule.onNodeWithText("  bluetooth is off").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun logLineStartsAndShowsTheRecording() {
        var taps = 0
        rule.setContent { TerminalTheme { SignalScreen(snapshot, onLogTap = { taps++ }) } }
        rule.onNodeWithText("[log] tap to record a trip").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun recordingStaysVisibleOnEveryTab() {
        val recording = snapshot.copy(log = LogStatus(recording = true, file = "sigview-1211-2315.csv", rows = 12))
        rule.setContent { TerminalTheme { SignalScreen(recording, initialSection = SignalSection.BLUETOOTH) } }
        rule.onNodeWithText("[rec] 12 rows  tap to stop").assertIsDisplayed()
        rule.onNodeWithText("  file sigview-1211-2315.csv").assertIsDisplayed()
    }
}
