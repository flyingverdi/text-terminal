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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import dev.textterminal.core.Aircraft
import dev.textterminal.core.Facing
import dev.textterminal.core.RadarFormat
import dev.textterminal.core.RadarInput
import dev.textterminal.core.RadarLine
import dev.textterminal.core.RadarPlace
import dev.textterminal.core.RadarView
import dev.textterminal.core.Tint

object RadarTags {
    const val SCREEN = "radar"
    const val LIST = "radar_list"
    const val RANGE = "radar_range"
    fun tab(view: RadarView?) = "radar_tab:${view?.title ?: "all"}"
}

/** Same size as Signal Viewer and Sky and Time, so a [RadarFormat.WIDTH]-character line fits the Jelly Star. */
private val RadarText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/**
 * The `radar` side app as terminal text. Stateless apart from the chosen tab
 * and which flights are opened up, so tests drive it with a fixed [input]
 * and [nowMs] (elapsed ms, the same clock as [RadarInput.fetchedAtMs]).
 * [facing] (the phone's compass) adds a compass ribbon over the map.
 * Tapping the range steps it with [onRangeTap]; tapping a problem line (such
 * as "allow location") calls [onProblemTap]; tapping a flight shows or hides
 * its details.
 */
@Composable
fun RadarScreen(
    input: RadarInput,
    rangeNm: Int,
    nowMs: Long,
    initialView: RadarView? = null,
    facing: Facing? = null,
    onRangeTap: () -> Unit = {},
    onProblemTap: () -> Unit = {},
) {
    var view by rememberSaveable { mutableStateOf(initialView) }
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    val lines = RadarFormat.lines(input, rangeNm, nowMs, view?.let { setOf(it) } ?: RadarView.entries.toSet(), expanded.toSet(), facing)

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(RadarTags.SCREEN),
    ) {
        Text("$ radar", style = RadarText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            (listOf<RadarView?>(null) + RadarView.entries).forEach { v ->
                val selected = v == view
                Text(
                    if (selected) "[${v?.title ?: "all"}]" else " ${v?.title ?: "all"} ",
                    style = RadarText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { view = v }
                        .testTag(RadarTags.tab(v)),
                )
            }
            Text(
                " <${rangeNm}nm>",
                style = RadarText,
                color = Gotham.foregroundBright,
                modifier = Modifier.clickable(onClick = onRangeTap).testTag(RadarTags.RANGE),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(RadarTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                val hex = line.hex
                Text(
                    colored(line),
                    style = RadarText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == RadarLine.Kind.HEADER || line.kind == RadarLine.Kind.ALERT) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    color = kindColor(line.kind),
                    modifier = when {
                        line.kind == RadarLine.Kind.PROBLEM -> Modifier.fillMaxWidth().clickable(onClick = onProblemTap)
                        hex != null -> Modifier.fillMaxWidth().clickable {
                            expanded = if (hex in expanded) expanded - hex else expanded + hex
                            if (view == RadarView.MAP) view = null
                        }
                        else -> Modifier
                    },
                )
            }
        }
    }
}

private fun kindColor(kind: RadarLine.Kind): Color = when (kind) {
    RadarLine.Kind.HEADER -> Gotham.cyan
    RadarLine.Kind.COLUMNS -> Gotham.magenta
    RadarLine.Kind.STAT -> Gotham.foregroundBright
    RadarLine.Kind.ROW -> Gotham.foreground
    RadarLine.Kind.ALERT -> Gotham.red
    RadarLine.Kind.DIM -> Gotham.foregroundDim
    RadarLine.Kind.PROBLEM -> Gotham.orange
}

private fun tintColor(tint: Tint): Color = when (tint) {
    Tint.GREEN -> Gotham.green
    Tint.YELLOW -> Gotham.yellow
    Tint.ORANGE -> Gotham.orange
    Tint.RED -> Gotham.red
    Tint.CYAN -> Gotham.cyan
    Tint.PURPLE -> Gotham.purple
    Tint.MAGENTA -> Gotham.magenta
    Tint.DIM -> Gotham.foregroundDim
    Tint.BRIGHT -> Gotham.foregroundBright
}

/** [line] with its spans (map labels by height, the legend) coloured. */
private fun colored(line: RadarLine): AnnotatedString {
    if (line.spans.isEmpty()) return AnnotatedString(line.text)
    return buildAnnotatedString {
        append(line.text)
        line.spans.forEach { span ->
            val end = span.end.coerceAtMost(line.text.length)
            if (span.start in 0 until end) addStyle(SpanStyle(color = tintColor(span.tint)), span.start, end)
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun RadarScreenPreview() {
    val home = RadarPlace(51.47, -0.4543)
    val input = RadarInput(
        place = home,
        aircraft = listOf(
            Aircraft("4ca7b5", 51.57, -0.45, callsign = "RYR12AB", type = "B738", altFt = 35000, speedKt = 451.0, track = 90.0),
            Aircraft("400f01", 51.471, -0.46, callsign = "BAW9", type = "B77W", onGround = true, speedKt = 12.0),
            Aircraft("2a1b3c", 51.40, -0.30, altFt = 4200, speedKt = 180.0, track = 180.0, vertRateFpm = -1100),
        ),
        fetchedAtMs = 0,
        source = "adsb.lol",
    )
    TerminalTheme { RadarScreen(input, 25, 3_000, facing = Facing(20.0)) }
}
