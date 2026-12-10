package dev.textterminal.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.textterminal.core.AppEntry
import dev.textterminal.core.AppFilter
import dev.textterminal.launcher.ui.LauncherScreen
import dev.textterminal.launcher.ui.Tags
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val apps = listOf("Calculator", "Camera", "Maps").map { AppEntry(it, "p.$it", "Main") }
    private val launched = mutableListOf<AppEntry>()

    private fun show() {
        rule.setContent {
            var query by remember { mutableStateOf("") }
            TerminalTheme {
                LauncherScreen(
                    apps = AppFilter.filter(apps, query),
                    query = query,
                    now = LocalDateTime.of(2026, 12, 9, 23, 7),
                    onQueryChange = { query = it },
                    onLaunch = { launched += it },
                    onLongPress = {},
                )
            }
        }
    }

    @Test
    fun showsClockAndDate() {
        show()
        rule.onNodeWithTag(Tags.CLOCK).assertIsDisplayed()
        rule.onNodeWithText("[11:07 PM] 12/09/2026").assertIsDisplayed()
    }

    @Test
    fun promptShowsABlockCursor() {
        show()
        rule.onNodeWithTag(Tags.CURSOR, useUnmergedTree = true).assertExists()
    }

    @Test
    fun showsAppCount() {
        show()
        rule.onNodeWithText("# 3 apps").assertIsDisplayed()
    }

    @Test
    fun noMatchShowsAMessage() {
        show()
        rule.onNodeWithTag(Tags.SEARCH).performTextInput("xyz")
        rule.onNodeWithText("# no match for 'xyz'").assertIsDisplayed()
    }

    @Test
    fun listsEveryApp() {
        show()
        apps.forEach { rule.onNodeWithText(it.label).assertIsDisplayed() }
    }

    @Test
    fun tappingAnAppLaunchesIt() {
        show()
        rule.onNodeWithText("Maps").performClick()
        assertEquals(listOf("Maps"), launched.map { it.label })
    }

    @Test
    fun typingFiltersAndEnterLaunchesTheTopMatch() {
        show()
        rule.onNodeWithTag(Tags.SEARCH).performTextInput("cam")
        rule.onNodeWithText("Calculator").assertDoesNotExist()
        rule.onNodeWithTag(Tags.SEARCH).performImeAction()
        assertEquals(listOf("Camera"), launched.map { it.label })
    }
}
