package dev.textterminal.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.textterminal.core.IrRemote
import dev.textterminal.core.IrRemotes
import dev.textterminal.core.OutputLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object IrTags {
    const val SCREEN = "ir"
    const val STATUS = "ir_status"
    const val EXIT = "ir_exit"
    fun button(name: String) = "ir:$name"
}

/** Held this long, a button starts repeating, for volume and channel. */
private const val REPEAT_START_MS = 400L
private const val REPEAT_EVERY_MS = 150L

/**
 * An IR remote, full screen, in the launcher's Gotham colours. Each button is
 * a bracketed word; a tap sends it once and holding it repeats. Back or
 * [exit] returns to the prompt. Nothing runs while no button is held.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IrRemoteScreen(remote: IrRemote, status: OutputLine?, onPress: (String) -> Unit, onExit: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    BackHandler(onBack = onExit)

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            // Swallow taps between buttons so they don't reach the home screen below.
            .pointerInput(Unit) { detectTapGestures { } }
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(IrTags.SCREEN),
    ) {
        Text("ir: ${remote.name}", style = TerminalText, color = Gotham.cyan)
        Text(if (remote.builtIn) "built-in" else "${remote.buttons.size} buttons", style = TerminalText, color = Gotham.comment)
        Text("─".repeat(22), style = TerminalText, color = Gotham.selection, maxLines = 1)
        FlowRow(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            remote.buttons.forEach { b -> IrKey(b.name, onPress) }
        }
        Spacer(Modifier.weight(1f))
        Text(
            status?.text ?: "tap to send, hold to repeat",
            style = TerminalText,
            color = when (status?.kind) {
                null -> Gotham.comment
                OutputLine.Kind.ERROR -> Gotham.red
                else -> Gotham.green
            },
            modifier = Modifier.testTag(IrTags.STATUS),
        )
        Text(
            "[exit]",
            style = TerminalText,
            color = Gotham.foregroundDim,
            modifier = Modifier
                .padding(top = 4.dp)
                .heightIn(min = 40.dp)
                .wrapContentHeight()
                .clickable(onClick = onExit)
                .testTag(IrTags.EXIT),
        )
    }
}

@Composable
private fun IrKey(name: String, onPress: (String) -> Unit) {
    val press by rememberUpdatedState(onPress)
    val scope = rememberCoroutineScope()
    Text(
        "[$name]",
        style = TerminalText,
        color = Gotham.foregroundBright,
        modifier = Modifier
            .background(Gotham.backgroundAlt)
            .heightIn(min = 40.dp)
            .wrapContentHeight()
            .padding(horizontal = 6.dp)
            .semantics {
                role = Role.Button
                onClick { press(name); true }
            }
            .pointerInput(name) {
                detectTapGestures(onPress = {
                    press(name)
                    val repeat = scope.launch {
                        delay(REPEAT_START_MS)
                        while (true) {
                            press(name)
                            delay(REPEAT_EVERY_MS)
                        }
                    }
                    tryAwaitRelease()
                    repeat.cancel()
                })
            }
            .testTag(IrTags.button(name)),
    )
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun IrRemoteScreenPreview() {
    IrRemoteScreen(IrRemotes.PRESETS[1], OutputLine("ir: lg vol+", OutputLine.Kind.INFO), onPress = {}, onExit = {})
}
