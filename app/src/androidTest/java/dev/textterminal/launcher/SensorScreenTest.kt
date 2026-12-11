package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.SensorFormat
import dev.textterminal.core.SensorKind
import dev.textterminal.core.SensorSection
import dev.textterminal.core.SensorSnapshot
import dev.textterminal.core.SensorState
import dev.textterminal.launcher.ui.SensorScreen
import dev.textterminal.launcher.ui.SensorTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SensorScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun s(kind: SensorKind, vararg v: Double) = SensorState(kind).withReading(v.toList())

    private val snapshot = SensorSnapshot(
        listOf(
            s(SensorKind.ACCEL, 0.0, 0.0, 9.81),
            s(SensorKind.GYRO, 0.0, 0.0, 0.0),
            s(SensorKind.MAG, 0.0, 20.0, -40.0),
            SensorState(SensorKind.PRESSURE, available = false),
            s(SensorKind.LIGHT, 320.0),
            SensorState(SensorKind.PROXIMITY, maxRange = 5.0).withReading(listOf(0.0)),
        ).associateBy { it.kind },
    )

    @Test
    fun opensOnTheLevelThenSwitchesTabs() {
        rule.setContent { TerminalTheme { SensorScreen(snapshot, initialSection = SensorSection.LEVEL) } }
        rule.onNodeWithTag(SensorTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText(SensorFormat.header("level", "flat").text).assertIsDisplayed()
        rule.onNodeWithText(SensorFormat.header("baro", "hPa").text).assertDoesNotExist()

        rule.onNodeWithTag(SensorTags.tab(SensorSection.ENV)).performClick()
        rule.onNodeWithText("  not on this phone").assertIsDisplayed()
        rule.onNodeWithText("  indoor").assertIsDisplayed()
        rule.onNodeWithText("  NEAR  0.0 cm").assertIsDisplayed()
        rule.onNodeWithText(SensorFormat.header("level", "flat").text).assertDoesNotExist()
    }

    @Test
    fun compassPointsNorth() {
        rule.setContent { TerminalTheme { SensorScreen(snapshot, initialSection = SensorSection.MAG) } }
        rule.onNodeWithText(SensorFormat.header("compass", "0° N").text).assertIsDisplayed()
    }
}
