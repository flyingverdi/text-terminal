package dev.textterminal.launcher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.NfcState
import dev.textterminal.core.NfcStatus
import dev.textterminal.core.NfcTag
import dev.textterminal.core.unhex
import dev.textterminal.launcher.ui.NfcScreen
import dev.textterminal.launcher.ui.NfcTags
import dev.textterminal.launcher.ui.TerminalTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NfcScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun showsTheLastTag() {
        val tag = NfcTag(unhex("04A23B1C5D8000"), listOf("NfcA", "MifareUltralight"), chip = "NTAG215")
        rule.setContent { TerminalTheme { NfcScreen(NfcState(NfcStatus.READY, tag, 1)) } }
        rule.onNodeWithTag(NfcTags.SCREEN).assertIsDisplayed()
        rule.onNodeWithText("  NTAG215").assertIsDisplayed()
        rule.onNodeWithText("  uid 04:A2:3B:1C:5D:80:00").assertIsDisplayed()
    }

    @Test
    fun tappingNfcIsOffOpensSettings() {
        var taps = 0
        rule.setContent { TerminalTheme { NfcScreen(NfcState(NfcStatus.OFF), onProblemTap = { taps++ }) } }
        rule.onNodeWithText("  NFC is off: tap to turn on").performClick()
        assertEquals(1, taps)
    }
}
