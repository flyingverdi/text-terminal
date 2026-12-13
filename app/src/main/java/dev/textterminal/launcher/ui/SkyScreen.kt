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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.ClockReading
import dev.textterminal.core.Observer
import dev.textterminal.core.SkyCalc
import dev.textterminal.core.SkyFormat
import dev.textterminal.core.SkyInput
import dev.textterminal.core.SkyLine
import dev.textterminal.core.SkyLocation
import dev.textterminal.core.SkyReport
import dev.textterminal.core.SkySection
import java.time.ZonedDateTime

object SkyTags {
    const val SCREEN = "sky"
    const val LIST = "sky_list"
    fun tab(section: SkySection?) = "sky_tab:${section?.title ?: "all"}"
}

/** Same size as Signal Viewer, so a [SkyFormat.WIDTH]-character line fits the Jelly Star. */
private val SkyText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/**
 * The `sky` side app as terminal text. The tabs wrap onto a second row. Stateless apart from the chosen tab,
 * so tests drive it with a fixed [SkyInput], [report] and [now]. A tap on a
 * problem line (such as "allow location") calls [onProblemTap].
 */
@Composable
fun SkyScreen(
    input: SkyInput,
    report: SkyReport?,
    now: ZonedDateTime,
    initialSection: SkySection? = null,
    onProblemTap: () -> Unit = {},
) {
    var section by rememberSaveable { mutableStateOf(initialSection) }
    val lines = if (report == null) {
        listOf(SkyLine(" working out the sky...", SkyLine.Kind.DIM))
    } else {
        SkyFormat.lines(input, report, now, section?.let { setOf(it) } ?: SkySection.entries.toSet())
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(SkyTags.SCREEN),
    ) {
        Text("$ sky", style = SkyText, color = Gotham.foregroundBright)
        Column(Modifier.padding(vertical = 6.dp)) {
            tabRows().forEach { row ->
                Row {
                    row.forEach { s ->
                        val selected = s == section
                        Text(
                            if (selected) "[${s?.title ?: "all"}]" else " ${s?.title ?: "all"} ",
                            style = SkyText,
                            color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clickable { section = s }
                                .testTag(SkyTags.tab(s)),
                        )
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(SkyTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                Text(
                    marked(line),
                    style = SkyText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == SkyLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        SkyLine.Kind.HEADER -> Gotham.cyan
                        SkyLine.Kind.COLUMNS -> Gotham.magenta
                        SkyLine.Kind.STAT -> Gotham.foregroundBright
                        SkyLine.Kind.ACTIVE -> Gotham.green
                        SkyLine.Kind.ROW -> Gotham.foreground
                        SkyLine.Kind.DIM -> Gotham.foregroundDim
                        SkyLine.Kind.PROBLEM -> Gotham.orange
                    },
                    modifier = if (line.kind == SkyLine.Kind.PROBLEM) {
                        Modifier.fillMaxWidth().clickable(onClick = onProblemTap)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

/** The tabs ("all" first) split into rows that each fit [SkyFormat.WIDTH] characters. */
internal fun tabRows(): List<List<SkySection?>> {
    val rows = mutableListOf<MutableList<SkySection?>>(mutableListOf())
    var used = 0
    (listOf<SkySection?>(null) + SkySection.entries).forEach { s ->
        val width = (s?.title ?: "all").length + 2
        if (used + width > SkyFormat.WIDTH && rows.last().isNotEmpty()) {
            rows += mutableListOf<SkySection?>()
            used = 0
        }
        rows.last() += s
        used += width
    }
    return rows
}

/** [line] with its marked columns (the Sun, Moon and planets on the map) in yellow. */
private fun marked(line: SkyLine): AnnotatedString {
    if (line.marks.isEmpty()) return AnnotatedString(line.text)
    return buildAnnotatedString {
        append(line.text)
        line.marks.filter { it < line.text.length }.forEach {
            addStyle(SpanStyle(color = Gotham.yellow, fontWeight = FontWeight.Bold), it, it + 1)
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun SkyScreenPreview() {
    val input = SkyInput(
        location = SkyLocation(Observer(40.71, -74.01), 4.0, fromGps = true),
        clock = ClockReading(vsGpsMs = 84.0, fromGnssClock = true, vsNetworkMs = -12.0),
    )
    val now = ZonedDateTime.now()
    TerminalTheme { SkyScreen(input, SkyCalc.report(input, now.toInstant(), now.zone), now) }
}
