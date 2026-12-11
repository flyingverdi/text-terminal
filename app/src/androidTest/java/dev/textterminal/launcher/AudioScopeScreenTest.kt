package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.AudioAnalyser
import dev.textterminal.core.ScopeState
import dev.textterminal.core.Weighting
import dev.textterminal.launcher.ui.AudioScopeScreen
import dev.textterminal.launcher.ui.AudioScopeTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class AudioScopeScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun toneState(): ScopeState {
        val analyser = AudioAnalyser(48000)
        val samples = ShortArray(4096) { (3277 * sin(2 * PI * 440 * it / 48000)).roundToInt().toShort() }
        var s = ScopeState(calibration = 100, weighting = Weighting.Z)
        repeat(5) { s = s.next(analyser.analyse(samples), it * 100L) }
        return s
    }

    @Test
    fun showsTheLevelAndTheTone() {
        rule.setContent { TerminalTheme { AudioScopeScreen(toneState()) } }
        rule.onNodeWithTag(AudioScopeTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("tone 440 Hz", substring = true).assertIsDisplayed()
        rule.onNodeWithText(" min  77  avg  77  max  77").assertIsDisplayed()
    }

    @Test
    fun buttonsAndProblemLineCallBack() {
        val calls = mutableListOf<String>()
        rule.setContent {
            TerminalTheme {
                AudioScopeScreen(
                    ScopeState(problem = "tap to allow mic access"),
                    onHold = { calls += "hold" },
                    onReset = { calls += "reset" },
                    onWeighting = { calls += "weighting" },
                    onCalibrate = { calls += "cal $it" },
                    onProblemTap = { calls += "problem" },
                )
            }
        }
        rule.onNodeWithTag(AudioScopeTags.HOLD).performClick()
        rule.onNodeWithTag(AudioScopeTags.RESET).performClick()
        rule.onNodeWithTag(AudioScopeTags.WEIGHTING).performClick()
        rule.onNodeWithTag(AudioScopeTags.CAL_DOWN).performClick()
        rule.onNodeWithTag(AudioScopeTags.CAL_UP).performClick()
        rule.onNodeWithText("tap to allow mic access").performClick()
        assertEquals(listOf("hold", "reset", "weighting", "cal -1", "cal 1", "problem"), calls)
    }
}
