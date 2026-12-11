package dev.textterminal.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.HackLine
import dev.textterminal.core.HackScript
import kotlin.random.Random
import kotlinx.coroutines.delay

object HackTags {
    const val SCREEN = "hack"
}

/**
 * Classic green-on-black phosphor colours for the `hack` joke. Deliberately
 * not Gotham: this is the "movie hacker" look.
 */
private object Phosphor {
    val background = Color.Black
    val bright = Color(0xFF33FF66)
    val normal = Color(0xFF22CC4E)
    val dim = Color(0xFF16803A)
}

private val HackText = TerminalText.copy(fontSize = 12.sp, color = Phosphor.normal)

/** One line on screen and how to colour it. */
private data class ShownLine(val text: String, val kind: HackLine.Kind)

/**
 * Plays a [HackScript] full screen. Commands type themselves out, progress
 * bars fill in place, and it ends on ACCESS GRANTED. A tap while it plays
 * skips to the end; a tap at the end, Back, or Home closes it.
 *
 * The script is a fixed list of about 50 lines that takes 15 to 25 seconds,
 * so nothing keeps running once it has finished.
 */
@Composable
fun HackScreen(script: List<HackLine>, onExit: () -> Unit) {
    // How many script lines have fully appeared, and how much of the next
    // command has been typed.
    var shown by remember(script) { mutableIntStateOf(0) }
    var typed by remember(script) { mutableIntStateOf(0) }
    val done = shown >= script.size

    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    BackHandler(onBack = onExit)

    LaunchedEffect(script) {
        while (shown < script.size) {
            val line = script[shown]
            delay(line.delayMs)
            if (line.kind == HackLine.Kind.COMMAND) {
                for (i in 1..line.text.length) {
                    if (shown >= script.size) break
                    typed = i
                    delay(HackScript.TYPE_MS_PER_CHAR)
                }
            }
            typed = 0
            if (shown < script.size) shown++
        }
    }

    val lines = remember(script, shown, typed) { visibleLines(script, shown, typed) }
    val state = rememberLazyListState()
    // Keep the newest line, or the closing hint, in view.
    LaunchedEffect(lines.size, done) { state.scrollToItem(if (done) lines.size else lines.lastIndex) }

    LazyColumn(
        state = state,
        modifier = Modifier
            .fillMaxSize()
            .background(Phosphor.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (done) onExit() else shown = script.size
            }
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(HackTags.SCREEN),
    ) {
        items(lines) { line ->
            when (line.kind) {
                HackLine.Kind.GRANTED -> Text(
                    line.text,
                    style = HackText,
                    color = Phosphor.bright,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (line.text == "ACCESS GRANTED") 20.sp else 12.sp,
                )
                else -> Text(
                    line.text,
                    style = HackText,
                    softWrap = false,
                    maxLines = 1,
                    color = when (line.kind) {
                        HackLine.Kind.COMMAND -> Phosphor.bright
                        HackLine.Kind.NOISE -> Phosphor.dim
                        else -> Phosphor.normal
                    },
                )
            }
        }
        if (done) {
            item { Text("\n[ tap to exit ]", style = HackText, color = Phosphor.dim) }
        }
    }
}

/**
 * The lines on screen after [shown] script lines, with progress steps
 * overwriting the bar above them, plus the command being typed and a cursor.
 */
private fun visibleLines(script: List<HackLine>, shown: Int, typed: Int): List<ShownLine> {
    val out = mutableListOf<ShownLine>()
    script.take(shown).forEach { line ->
        val text = if (line.kind == HackLine.Kind.COMMAND) "$ ${line.text}" else line.text
        if (line.replacesPrevious && out.isNotEmpty()) out.removeAt(out.lastIndex)
        out += ShownLine(text, line.kind)
    }
    val next = script.getOrNull(shown)
    when {
        next == null -> {}
        next.kind == HackLine.Kind.COMMAND -> out += ShownLine("$ ${next.text.take(typed)}█", HackLine.Kind.COMMAND)
        else -> out += ShownLine("█", HackLine.Kind.OUTPUT)
    }
    return out
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun HackScreenPreview() {
    HackScreen(HackScript.generate("nasa", Random(1)), onExit = {})
}
