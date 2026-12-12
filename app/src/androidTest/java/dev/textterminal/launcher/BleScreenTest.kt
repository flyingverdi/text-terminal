package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.BleAdvert
import dev.textterminal.core.BleDevice
import dev.textterminal.core.BleSnapshot
import dev.textterminal.launcher.ui.BleScreen
import dev.textterminal.launcher.ui.BleTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BleScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = 20 * 60_000L
    private val buds = BleAdvert(name = "Pixel Buds Pro", services = listOf("FE2C", "180F"))
    private val airTag = BleAdvert(manufacturer = mapOf(0x004C to listOf(0x12, 0x19) + List(25) { 0 }))

    private val snapshot = BleSnapshot(
        devices = listOf(
            BleDevice("00:11:22:33:44:55", -52, buds, firstSeenMs = now - 30_000, lastSeenMs = now),
            BleDevice("D0:01:02:03:04:05", -61, airTag, firstSeenMs = now - 14 * 60_000, lastSeenMs = now),
        ),
        nowMs = now,
    )

    @Test
    fun listsDevicesAndWarnsAboutAFollowingTracker() {
        rule.setContent { TerminalTheme { BleScreen(snapshot) } }
        rule.onNodeWithTag(BleTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("! with you 14m. yours?").assertIsDisplayed()
        rule.onNodeWithText(" Pixel Buds Pro     -52 ####").assertExists()

        rule.onNodeWithTag(BleTags.TAB_TRACKERS).performClick()
        rule.onNodeWithText(" Pixel Buds Pro     -52 ####").assertDoesNotExist()
        rule.onNodeWithText("!Find My away       -61 ###.").assertIsDisplayed()
    }

    @Test
    fun tappingADeviceShowsItsDetailsAndBackReturns() {
        rule.setContent { TerminalTheme { BleScreen(snapshot) } }
        rule.onNodeWithText(" Pixel Buds Pro     -52 ####").performClick()
        rule.onNodeWithText(" addr  00:11:22:33:44:55").assertIsDisplayed()
        rule.onNodeWithText("  180F Battery").assertExists()
        rule.onNodeWithText("< back").performClick()
        rule.onNodeWithText(" Pixel Buds Pro     -52 ####").assertIsDisplayed()
    }

    @Test
    fun opensOnTrackersAndTappingAProblemAsksAgain() {
        var taps = 0
        rule.setContent {
            TerminalTheme { BleScreen(BleSnapshot(problem = "bluetooth is off (tap)"), initialTrackersOnly = true, onProblemTap = { taps++ }) }
        }
        rule.onNodeWithText("$ blescan trackers").assertIsDisplayed()
        rule.onNodeWithText("  bluetooth is off (tap)").performClick()
        assertEquals(1, taps)
    }
}
