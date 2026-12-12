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
import dev.textterminal.core.SensorFormat
import dev.textterminal.core.SensorKind
import dev.textterminal.core.SensorLine
import dev.textterminal.core.SensorSection
import dev.textterminal.core.SensorSnapshot
import dev.textterminal.core.SensorState
import dev.textterminal.core.SensorTint

object SensorTags {
    const val SCREEN = "sensors"
    const val LIST = "sensors_list"
    fun tab(section: SensorSection?) = "sensors_tab:${section?.title ?: "all"}"
}

/** Same size as Signal Viewer, so a [SensorFormat.WIDTH]-character line fits the Jelly Star. */
private val SensorText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

private fun tint(t: SensorTint): Color = when (t) {
    SensorTint.GREEN -> Gotham.green
    SensorTint.YELLOW -> Gotham.yellow
    SensorTint.ORANGE -> Gotham.orange
    SensorTint.RED -> Gotham.red
    SensorTint.CYAN -> Gotham.cyan
    SensorTint.BRIGHT -> Gotham.foregroundBright
}

private fun styled(line: SensorLine): AnnotatedString = buildAnnotatedString {
    append(line.text)
    line.spans.forEach { s ->
        if (s.start in 0 until s.end && s.end <= line.text.length) addStyle(SpanStyle(color = tint(s.tint), fontWeight = FontWeight.Bold), s.start, s.end)
    }
}

/**
 * Sensor Viewer: live accelerometer, gyroscope, magnetometer, barometer,
 * light and proximity, with sparklines, a compass and a bubble level.
 * Stateless apart from the chosen tab, so tests drive it with a fake
 * [SensorSnapshot].
 */
@Composable
fun SensorScreen(snapshot: SensorSnapshot, initialSection: SensorSection? = null) {
    var section by rememberSaveable { mutableStateOf(initialSection) }
    val lines = SensorFormat.lines(snapshot, section?.let { setOf(it) } ?: SensorSection.entries.toSet())

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(SensorTags.SCREEN),
    ) {
        Text("$ sensors", style = SensorText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            (listOf<SensorSection?>(null) + SensorSection.entries).forEach { s ->
                val selected = s == section
                Text(
                    if (selected) "[${s?.title ?: "all"}]" else " ${s?.title ?: "all"} ",
                    style = SensorText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { section = s }
                        .testTag(SensorTags.tab(s)),
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(SensorTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                Text(
                    styled(line),
                    style = SensorText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == SensorLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        SensorLine.Kind.HEADER -> Gotham.cyan
                        SensorLine.Kind.STAT -> Gotham.foregroundBright
                        SensorLine.Kind.ROW -> Gotham.foreground
                        SensorLine.Kind.DIM -> Gotham.foregroundDim
                        SensorLine.Kind.PROBLEM -> Gotham.orange
                    },
                )
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun SensorScreenPreview() {
    fun s(kind: SensorKind, vararg v: Double) = SensorState(kind).withReading(v.toList())
    TerminalTheme {
        SensorScreen(
            SensorSnapshot(
                listOf(
                    s(SensorKind.ACCEL, 0.3, -0.2, 9.8),
                    s(SensorKind.GYRO, 0.01, 0.0, -0.02),
                    s(SensorKind.MAG, 5.0, 20.0, -40.0),
                    s(SensorKind.PRESSURE, 1012.4),
                    s(SensorKind.LIGHT, 320.0),
                    SensorState(SensorKind.PROXIMITY, maxRange = 5.0).withReading(listOf(5.0)),
                ).associateBy { it.kind },
            ),
        )
    }
}
