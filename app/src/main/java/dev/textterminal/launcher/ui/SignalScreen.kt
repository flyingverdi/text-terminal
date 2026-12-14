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
import dev.textterminal.core.BtDevice
import dev.textterminal.core.CellTower
import dev.textterminal.core.Constellation
import dev.textterminal.core.Facing
import dev.textterminal.core.GnssFix
import dev.textterminal.core.Satellite
import dev.textterminal.core.SignalFormat
import dev.textterminal.core.SignalLine
import dev.textterminal.core.SignalPart
import dev.textterminal.core.SignalSection
import dev.textterminal.core.SignalSnapshot
import dev.textterminal.core.Tint
import dev.textterminal.core.WifiNetwork

object SignalTags {
    const val SCREEN = "signal"
    const val LIST = "signal_list"
    const val LOG = "signal_log"
    fun tab(section: SignalSection?) = "signal_tab:${section?.title ?: "all"}"
}

/**
 * Smaller than the home screen so a [SignalFormat.WIDTH]-character line fits
 * the Jelly Star (28 x 0.6em at 13sp is 218dp of its 240dp), with extra line
 * spacing so the tables are easier to follow.
 */
private val SignalText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/** Red to green for signal levels 0 to 4. */
private fun levelColor(level: Int): Color = when (level) {
    4, 3 -> Gotham.green
    2 -> Gotham.yellow
    1 -> Gotham.orange
    else -> Gotham.red
}

private val dbmToken = Regex("-\\d+")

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

/**
 * [line] with its `#` bar and its first dBm figure coloured by strength,
 * then its own spans (constellation letters, sparklines, channel bars) on top.
 */
private fun colored(line: SignalLine): AnnotatedString {
    if (line.level == null && line.spans.isEmpty()) return AnnotatedString(line.text)
    return buildAnnotatedString {
        append(line.text)
        line.level?.let { level ->
            val style = SpanStyle(color = levelColor(level))
            Regex("#+").findAll(line.text).forEach { addStyle(style, it.range.first, it.range.last + 1) }
            dbmToken.find(line.text)?.let { addStyle(style, it.range.first, it.range.last + 1) }
        }
        line.spans.forEach { span ->
            val end = span.end.coerceAtMost(line.text.length)
            if (span.start in 0 until end) addStyle(SpanStyle(color = tintColor(span.tint)), span.start, end)
        }
    }
}

private fun kindColor(kind: SignalLine.Kind): Color = when (kind) {
    SignalLine.Kind.HEADER -> Gotham.cyan
    SignalLine.Kind.COLUMNS -> Gotham.magenta
    SignalLine.Kind.STAT -> Gotham.foregroundBright
    SignalLine.Kind.ACTIVE -> Gotham.green
    SignalLine.Kind.ROW -> Gotham.foreground
    SignalLine.Kind.DIM -> Gotham.foregroundDim
    SignalLine.Kind.PROBLEM -> Gotham.orange
    SignalLine.Kind.ACTION -> Gotham.foregroundBright
}

@Composable
private fun SignalRow(line: SignalLine, onTap: (() -> Unit)?) {
    Text(
        colored(line),
        style = SignalText,
        softWrap = false,
        maxLines = 1,
        fontWeight = if (line.kind == SignalLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
        color = kindColor(line.kind),
        modifier = if (onTap != null) Modifier.fillMaxWidth().clickable(onClick = onTap) else Modifier,
    )
}

/**
 * The `signal` side app: every radio the phone can hear, as terminal text.
 * Stateless apart from the chosen tab, so tests drive it with a fake
 * [SignalSnapshot]. A tap on a problem line (such as "allow access") calls
 * [onProblemTap]; a tap on the log line under the tabs calls [onLogTap].
 * [facing] (the phone's compass) adds a compass ribbon over the sky plot.
 */
@Composable
fun SignalScreen(
    snapshot: SignalSnapshot,
    initialSection: SignalSection? = null,
    facing: Facing? = null,
    onProblemTap: () -> Unit = {},
    onLogTap: () -> Unit = {},
) {
    var section by rememberSaveable { mutableStateOf(initialSection) }
    val lines = SignalFormat.lines(snapshot, section?.let { setOf(it) } ?: SignalSection.entries.toSet(), facing)

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(SignalTags.SCREEN),
    ) {
        Text("$ sigview", style = SignalText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            (listOf<SignalSection?>(null) + SignalSection.entries).forEach { s ->
                val selected = s == section
                Text(
                    if (selected) "[${s?.title ?: "all"}]" else " ${s?.title ?: "all"} ",
                    style = SignalText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { section = s }
                        .testTag(SignalTags.tab(s)),
                )
            }
        }
        // The walk/drive log stays put above the scrolling list, so it can be stopped from any tab.
        Column(Modifier.padding(bottom = 6.dp).testTag(SignalTags.LOG)) {
            SignalFormat.logLines(snapshot.log).forEach { line ->
                SignalRow(line, if (line.kind == SignalLine.Kind.DIM) null else onLogTap)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(SignalTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                SignalRow(line, if (line.kind == SignalLine.Kind.PROBLEM) onProblemTap else null)
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun SignalScreenPreview() {
    TerminalTheme {
        SignalScreen(
            SignalSnapshot(
                cells = SignalPart(
                    listOf(
                        CellTower("LTE", true, "310-260", 12345, 123456789L, 301, 66986, 66, -95, -10, 12.5, 3),
                        CellTower("NR", false, pci = 1007, channel = 650016, band = 77, dbm = -101, snr = -3.0, level = 2),
                    ),
                ),
                satellites = SignalPart(
                    listOf(
                        Satellite(Constellation.GPS, 12, 38.0, 45.0, 270.0, true, 1575.42e6),
                        Satellite(Constellation.GALILEO, 5, 44.0, 70.0, 10.0, true, 1176.45e6),
                    ),
                ),
                fix = GnssFix(4.0, 1, 120.0),
                wifi = SignalPart(listOf(WifiNetwork("home", "a", -48, 5180, connected = true))),
                bluetooth = SignalPart(listOf(BtDevice("Buds", "00:11:22:33:44:55", -60))),
            ),
            facing = Facing(20.0),
        )
    }
}
