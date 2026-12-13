package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.Aircraft
import dev.textterminal.core.Facing
import dev.textterminal.core.RadarInput
import dev.textterminal.core.RadarPlace
import dev.textterminal.core.RadarView
import dev.textterminal.launcher.ui.RadarScreen
import dev.textterminal.launcher.ui.RadarTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RadarScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val input = RadarInput(
        place = RadarPlace(51.47, -0.4543),
        aircraft = listOf(
            Aircraft(
                "4ca7b5", 51.57, -0.4543, callsign = "RYR12AB", registration = "EI-DCL", type = "B738",
                description = "BOEING 737-800", altFt = 35000, speedKt = 451.0, squawk = "2341",
            ),
        ),
        fetchedAtMs = 0,
        source = "adsb.lol",
    )

    @Test
    fun showsTheMapAndListThenOneTab() {
        rule.setContent { TerminalTheme { RadarScreen(input, 25, 3_000) } }
        rule.onNodeWithTag(RadarTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText(" 1 aircraft within 25nm").assertIsDisplayed()
        rule.onNodeWithText(" upd 3s ago via adsb.lol").assertIsDisplayed()

        rule.onNodeWithTag(RadarTags.tab(RadarView.LIST)).performClick()
        rule.onNodeWithText("1 RYR12AB   35k  451  6.0 N").assertIsDisplayed()
        rule.onNodeWithText(" + you  rings 12.5/25nm").assertDoesNotExist()
    }

    @Test
    fun tapAFlightForDetails() {
        rule.setContent { TerminalTheme { RadarScreen(input, 25, 0, initialView = RadarView.LIST) } }
        rule.onNodeWithText("  B738  reg EI-DCL").assertDoesNotExist()
        rule.onNodeWithText("1 RYR12AB   35k  451  6.0 N").performClick()
        rule.onNodeWithText("  B738  reg EI-DCL").assertIsDisplayed()
    }

    @Test
    fun rangeAndLocationTaps() {
        var range = 0
        var asks = 0
        rule.setContent {
            TerminalTheme {
                RadarScreen(RadarInput(placeProblem = "allow location (tap)"), 25, 0, onRangeTap = { range++ }, onProblemTap = { asks++ })
            }
        }
        rule.onNodeWithTag(RadarTags.RANGE).performClick()
        rule.onNodeWithText(" allow location (tap)").performClick()
        rule.runOnIdle { assert(range == 1 && asks == 1) }
    }

    @Test
    fun compassRibbonShowsTheHeading() {
        rule.setContent { TerminalTheme { RadarScreen(input, 25, 0, initialView = RadarView.MAP, facing = Facing(90.0)) } }
        rule.onNodeWithText("              ^ 090 E").assertIsDisplayed()
    }
}
