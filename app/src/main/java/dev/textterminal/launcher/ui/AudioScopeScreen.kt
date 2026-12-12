package dev.textterminal.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.AudioAnalyser
import dev.textterminal.core.AudioFormat
import dev.textterminal.core.ScopeLine
import dev.textterminal.core.ScopeState
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

object AudioScopeTags {
    const val SCREEN = "audio_scope"
    const val LIST = "audio_scope_list"
    const val HOLD = "audio_scope_hold"
    const val RESET = "audio_scope_reset"
    const val WEIGHTING = "audio_scope_weighting"
    const val CAL_DOWN = "audio_scope_cal_down"
    const val CAL_UP = "audio_scope_cal_up"
}

/** Same size as Signal Viewer: a [AudioFormat.WIDTH]-character line fits the Jelly Star at 13sp. */
private val ScopeText = TerminalText.copy(fontSize = 13.sp, lineHeight = 16.sp)

/** Green for everyday levels, yellow when loud, red when harmful. */
private fun loudness(db: Double): Color = when {
    db < 70 -> Gotham.green
    db < 85 -> Gotham.yellow
    else -> Gotham.red
}

/** Spectrum rows: red near full scale, yellow in the middle, green below. */
private fun rowColor(row: Int): Color = when {
    row < 2 -> Gotham.red
    row < 5 -> Gotham.yellow
    else -> Gotham.green
}

/** [line] with its meter cells or spectrum bars coloured. */
private fun colored(line: ScopeLine, state: ScopeState): AnnotatedString = when (line.kind) {
    ScopeLine.Kind.METER -> buildAnnotatedString {
        append(line.text)
        val cells = line.text.length - 2
        line.text.forEachIndexed { i, ch ->
            if (ch == '#' || ch == '|') {
                val db = AudioFormat.METER_LOW + (i - 0.5) / cells * (AudioFormat.METER_HIGH - AudioFormat.METER_LOW)
                addStyle(SpanStyle(color = loudness(db)), i, i + 1)
            }
        }
    }
    ScopeLine.Kind.BARS -> buildAnnotatedString {
        append(line.text)
        val axis = line.text.indexOf('|') + 1
        addStyle(SpanStyle(color = Gotham.foregroundDim), 0, axis)
        addStyle(SpanStyle(color = rowColor(line.row ?: 0)), axis, line.text.length)
    }
    ScopeLine.Kind.LEVEL -> buildAnnotatedString {
        append(line.text)
        state.level?.let { addStyle(SpanStyle(color = loudness(it)), 0, line.text.indexOf("dB").coerceAtLeast(0)) }
    }
    else -> AnnotatedString(line.text)
}

@Composable
private fun ScopeButton(text: String, tag: String, active: Boolean = false, onClick: () -> Unit) {
    Text(
        "[$text]",
        style = ScopeText,
        color = if (active) Gotham.cyan else Gotham.foreground,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.clickable(onClick = onClick).padding(end = 6.dp).testTag(tag),
    )
}

/**
 * The `scope` side app: the dB meter above the spectrum, as terminal text.
 * Stateless, so tests drive it with a [ScopeState]. A tap on a problem line
 * (such as "allow mic access") calls [onProblemTap].
 */
@Composable
fun AudioScopeScreen(
    state: ScopeState,
    onHold: () -> Unit = {},
    onReset: () -> Unit = {},
    onWeighting: () -> Unit = {},
    onCalibrate: (Int) -> Unit = {},
    onProblemTap: () -> Unit = {},
) {
    val lines = AudioFormat.lines(state)
    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(AudioScopeTags.SCREEN),
    ) {
        Text("$ scope", style = ScopeText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            ScopeButton("hold", AudioScopeTags.HOLD, active = state.held, onClick = onHold)
            ScopeButton("reset", AudioScopeTags.RESET, onClick = onReset)
            ScopeButton(state.weighting.label, AudioScopeTags.WEIGHTING, onClick = onWeighting)
            ScopeButton("-", AudioScopeTags.CAL_DOWN) { onCalibrate(-1) }
            ScopeButton("+", AudioScopeTags.CAL_UP) { onCalibrate(+1) }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(AudioScopeTags.LIST)) {
            items(lines) { line ->
                Text(
                    colored(line, state),
                    style = ScopeText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == ScopeLine.Kind.HEADER || line.kind == ScopeLine.Kind.LEVEL) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        ScopeLine.Kind.HEADER -> Gotham.cyan
                        ScopeLine.Kind.LEVEL -> Gotham.foregroundBright
                        ScopeLine.Kind.METER -> Gotham.foregroundDim
                        ScopeLine.Kind.STAT -> Gotham.foreground
                        ScopeLine.Kind.BARS -> Gotham.green
                        ScopeLine.Kind.AXIS -> Gotham.magenta
                        ScopeLine.Kind.DIM -> Gotham.foregroundDim
                        ScopeLine.Kind.PROBLEM -> Gotham.orange
                    },
                    modifier = if (line.kind == ScopeLine.Kind.PROBLEM) {
                        Modifier.fillMaxWidth().clickable(onClick = onProblemTap)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun AudioScopeScreenPreview() {
    val analyser = AudioAnalyser(48000)
    val samples = ShortArray(4096) { (8000 * sin(2 * PI * 440 * it / 48000)).roundToInt().toShort() }
    var state = ScopeState()
    repeat(20) { state = state.next(analyser.analyse(samples), it * 100L) }
    TerminalTheme { AudioScopeScreen(state) }
}
