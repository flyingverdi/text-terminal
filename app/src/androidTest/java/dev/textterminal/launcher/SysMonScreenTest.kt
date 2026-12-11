package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.BatteryInfo
import dev.textterminal.core.ChargeStatus
import dev.textterminal.core.CpuCore
import dev.textterminal.core.MemInfo
import dev.textterminal.core.SysInfo
import dev.textterminal.core.SysPart
import dev.textterminal.core.SysSection
import dev.textterminal.core.SysSnapshot
import dev.textterminal.launcher.ui.SysMonScreen
import dev.textterminal.launcher.ui.SysMonTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SysMonScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val g = 1_073_741_824L

    private val snapshot = SysSnapshot(
        info = SysInfo("Jelly Star", "13", uptimeSeconds = 3600),
        cores = SysPart(listOf(CpuCore(0, curKhz = 1_000_000, maxKhz = 2_000_000))),
        mem = SysPart(MemInfo(6 * g, 2 * g)),
        battery = SysPart(BatteryInfo(80, ChargeStatus.CHARGING, plug = "usb", currentRaw = 850_000)),
    )

    @Test
    fun showsEverythingThenOneTab() {
        rule.setContent { TerminalTheme { SysMonScreen(snapshot) } }
        rule.onNodeWithTag(SysMonTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("  Jelly Star  android 13").assertIsDisplayed()
        rule.onNodeWithText("  c0 [#####.....] 1.00/2.00G").assertIsDisplayed()

        rule.onNodeWithTag(SysMonTags.tab(SysSection.BATT)).performClick()
        rule.onNodeWithText("  +850mA").assertIsDisplayed()
        rule.onNodeWithText("  c0 [#####.....] 1.00/2.00G").assertDoesNotExist()
    }

    @Test
    fun opensOnTheAskedSection() {
        rule.setContent { TerminalTheme { SysMonScreen(snapshot, initialSection = SysSection.MEM) } }
        rule.onNodeWithText("  used 4.0G of 6.0G").assertIsDisplayed()
        rule.onNodeWithText("  Jelly Star  android 13").assertDoesNotExist()
    }
}
