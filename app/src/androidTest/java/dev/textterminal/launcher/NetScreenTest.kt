package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.LocalNet
import dev.textterminal.core.NetPart
import dev.textterminal.core.NetTab
import dev.textterminal.core.PingEvent
import dev.textterminal.core.PingRun
import dev.textterminal.core.PublicIp
import dev.textterminal.launcher.ui.NetScreen
import dev.textterminal.launcher.ui.NetTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val state = NetState(
        local = NetPart(LocalNet("wifi", "wlan0", "192.168.1.23", 24, gateway = "192.168.1.1")),
        public = NetPart(PublicIp("203.0.113.5")),
        ping = PingRun("1.1.1.1", listOf(PingEvent.Reply(1, "1.1.1.1", 57, 12.0)), sent = 1, running = false),
    )

    @Test
    fun showsAddressesAndSwitchesTabs() {
        val tapped = mutableListOf<NetTab>()
        val ran = mutableListOf<NetTab>()
        rule.setContent { TerminalTheme { NetScreen(state, onTab = { tapped += it }, onRun = { ran += it }) } }
        rule.onNodeWithTag(NetTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("  ip   192.168.1.23/24").assertIsDisplayed()
        rule.onNodeWithText("  ip   203.0.113.5").assertIsDisplayed()
        rule.onNodeWithTag(NetTags.tab(NetTab.LAN)).performClick()
        assertEquals(listOf(NetTab.LAN), tapped)
        rule.onNodeWithTag(NetTags.ACTION).performClick()
        assertEquals(listOf(NetTab.IP), ran)
    }

    @Test
    fun pingTabShowsHostFieldAndReplies() {
        rule.setContent { TerminalTheme { NetScreen(state.copy(tab = NetTab.PING)) } }
        rule.onNodeWithTag(NetTags.HOST).assertIsDisplayed()
        rule.onNodeWithText("  sent 1 recv 1 loss 0%").assertIsDisplayed()
    }
}
