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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.BtDevice
import dev.textterminal.core.CellTower
import dev.textterminal.core.Constellation
import dev.textterminal.core.GnssFix
import dev.textterminal.core.Satellite
import dev.textterminal.core.SignalFormat
import dev.textterminal.core.SignalLine
import dev.textterminal.core.SignalPart
import dev.textterminal.core.SignalSection
import dev.textterminal.core.SignalSnapshot
import dev.textterminal.core.WifiNetwork

object SignalTags {
    const val SCREEN = "signal"
    const val LIST = "signal_list"
    fun tab(section: SignalSection?) = "signal_tab:${section?.title ?: "all"}"
}

/** Smaller than the home screen so a [SignalFormat.WIDTH]-character line fits. */
private val SignalText = TerminalText.copy(fontSize = 12.sp)

/**
 * The `signal` side app: every radio the phone can hear, as terminal text.
 * Stateless apart from the chosen tab, so tests drive it with a fake
 * [SignalSnapshot]. A tap on a problem line (such as "allow access") calls
 * [onProblemTap].
 */
@Composable
fun SignalScreen(
    snapshot: SignalSnapshot,
    initialSection: SignalSection? = null,
    onProblemTap: () -> Unit = {},
) {
    var section by rememberSaveable { mutableStateOf(initialSection) }
    val lines = SignalFormat.lines(snapshot, section?.let { setOf(it) } ?: SignalSection.entries.toSet())

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(SignalTags.SCREEN),
    ) {
        Text("$ signal", style = SignalText, color = Gotham.foregroundBright)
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
        LazyColumn(Modifier.fillMaxWidth().testTag(SignalTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                Text(
                    line.text,
                    style = SignalText,
                    softWrap = false,
                    maxLines = 1,
                    color = when (line.kind) {
                        SignalLine.Kind.HEADER -> Gotham.cyan
                        SignalLine.Kind.ACTIVE -> Gotham.green
                        SignalLine.Kind.ROW -> Gotham.foreground
                        SignalLine.Kind.DIM -> Gotham.foregroundDim
                        SignalLine.Kind.PROBLEM -> Gotham.orange
                    },
                    modifier = if (line.kind == SignalLine.Kind.PROBLEM) {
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
                fix = GnssFix(4.0, 1),
                wifi = SignalPart(listOf(WifiNetwork("home", "a", -48, 5180, connected = true))),
                bluetooth = SignalPart(listOf(BtDevice("Buds", "00:11:22:33:44:55", -60))),
            ),
        )
    }
}
