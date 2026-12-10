package dev.textterminal.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.AppEntry
import dev.textterminal.core.ClockFormatter
import java.time.LocalDateTime
import kotlinx.coroutines.delay

object Tags {
    const val CLOCK = "clock"
    const val SEARCH = "search"
    const val APP_LIST = "app_list"
    const val CURSOR = "cursor"
    fun app(app: AppEntry) = "app:${app.key}"
}

/**
 * The whole home screen. Stateless, so tests can drive it with fake data.
 */
@Composable
fun LauncherScreen(
    apps: List<AppEntry>,
    query: String,
    now: LocalDateTime,
    onQueryChange: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = ClockFormatter.statusLine(now),
            style = TerminalText,
            color = Gotham.foregroundBright,
            modifier = Modifier.testTag(Tags.CLOCK),
        )
        Text(
            text = "# ${apps.size} apps",
            style = TerminalText,
            color = Gotham.comment,
            modifier = Modifier.padding(bottom = 6.dp),
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag(Tags.APP_LIST),
        ) {
            items(apps, key = { it.key }) { app ->
                AppRow(app, onLaunch, onLongPress)
            }
        }

        PromptLine(
            query = query,
            onQueryChange = onQueryChange,
            onSubmit = { apps.firstOrNull()?.let(onLaunch) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(app: AppEntry, onLaunch: (AppEntry) -> Unit, onLongPress: (AppEntry) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { onLaunch(app) }, onLongClick = { onLongPress(app) })
            .padding(vertical = 6.dp)
            .testTag(Tags.app(app)),
    ) {
        Text("> ", style = TerminalText, color = Gotham.green)
        Text(app.label, style = TerminalText)
    }
}

@Composable
private fun PromptLine(query: String, onQueryChange: (String) -> Unit, onSubmit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text("> ", style = TerminalText, color = Gotham.yellow)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TerminalText,
            // The block cursor below replaces the system cursor.
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onSubmit() }),
            decorationBox = { innerTextField ->
                Row {
                    innerTextField()
                    BlinkingCursor()
                }
            },
            modifier = Modifier.weight(1f).testTag(Tags.SEARCH),
        )
    }
}

/**
 * A terminal-style block cursor that blinks about twice a second.
 *
 * It flips a flag on a timer instead of running a continuous animation, so it
 * redraws only twice a second, and it stops blinking whenever the home screen
 * is not visible.
 */
@Composable
private fun BlinkingCursor() {
    var visible by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                visible = true
                delay(CURSOR_BLINK_MS)
                visible = false
                delay(CURSOR_BLINK_MS)
            }
        }
    }
    Text(
        text = "█",
        style = TerminalText,
        color = if (visible) Gotham.foreground else Color.Transparent,
        modifier = Modifier.testTag(Tags.CURSOR),
    )
}

private const val CURSOR_BLINK_MS = 530L

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun LauncherScreenPreview() {
    TerminalTheme {
        LauncherScreen(
            apps = listOf("Calculator", "Camera", "Clock", "Maps", "Phone").map { AppEntry(it, "p.$it", "Main") },
            query = "",
            now = LocalDateTime.of(2026, 12, 9, 23, 7),
            onQueryChange = {},
            onLaunch = {},
            onLongPress = {},
        )
    }
}
