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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.textterminal.core.AirportDb
import dev.textterminal.core.AtcFormat
import dev.textterminal.core.AtcInput
import dev.textterminal.core.AtcLine
import dev.textterminal.core.AtcTab
import dev.textterminal.core.AtcTap
import dev.textterminal.core.AtcWeather
import dev.textterminal.core.Metar
import dev.textterminal.core.Observer
import java.time.Instant

object AtcTags {
    const val SCREEN = "atc"
    const val LIST = "atc_list"
    fun tab(tab: AtcTab) = "atc_tab:${tab.title}"
}

/** Same size as Sky and Time, so an [AtcFormat.WIDTH]-character line fits the Jelly Star. */
private val AtcText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/**
 * The `atc` side app as terminal text. Stateless apart from the chosen tab,
 * so tests drive it with a fixed [input] and [now]. Taps on lines go to
 * [onTap]; picking an airport also switches to its frequencies, and
 * [onTab] hears every tab change (the weather tab fetches the METAR).
 */
@Composable
fun AtcScreen(
    input: AtcInput,
    now: Instant,
    initialTab: AtcTab = AtcTab.NEAR,
    onTap: (AtcTap) -> Unit = {},
    onTab: (AtcTab) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val list = rememberLazyListState()
    LaunchedEffect(tab) {
        onTab(tab)
        list.scrollToItem(0)
    }
    val lines = AtcFormat.lines(input, tab, now)
    val title = input.selected?.let { "$ atc ${it.ident.lowercase()}" } ?: "$ atc"

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(AtcTags.SCREEN),
    ) {
        Text(title, style = AtcText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            AtcTab.entries.forEach { t ->
                val selected = t == tab
                Text(
                    if (selected) "[${t.title}]" else " ${t.title} ",
                    style = AtcText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { tab = t }
                        .testTag(AtcTags.tab(t)),
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(AtcTags.LIST), state = list) {
            itemsIndexed(lines) { _, line ->
                val tap = line.tap
                Text(
                    line.text,
                    style = AtcText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = when (line.kind) {
                        AtcLine.Kind.HEADER, AtcLine.Kind.VFR, AtcLine.Kind.MVFR, AtcLine.Kind.IFR, AtcLine.Kind.LIFR ->
                            FontWeight.Bold
                        else -> FontWeight.Normal
                    },
                    color = when (line.kind) {
                        AtcLine.Kind.HEADER -> Gotham.cyan
                        AtcLine.Kind.COLUMNS -> Gotham.magenta
                        AtcLine.Kind.STAT -> Gotham.foregroundBright
                        AtcLine.Kind.ACTIVE -> Gotham.green
                        AtcLine.Kind.ROW -> Gotham.foreground
                        AtcLine.Kind.DIM -> Gotham.foregroundDim
                        AtcLine.Kind.PROBLEM -> Gotham.orange
                        AtcLine.Kind.LINK -> Gotham.yellow
                        AtcLine.Kind.VFR -> Gotham.green
                        AtcLine.Kind.MVFR -> Gotham.blue
                        AtcLine.Kind.IFR -> Gotham.red
                        AtcLine.Kind.LIFR -> Gotham.magenta
                    },
                    modifier = if (tap != null) {
                        Modifier.fillMaxWidth().clickable {
                            if (tap is AtcTap.Select) tab = AtcTab.FREQ
                            onTap(tap)
                        }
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
private fun AtcScreenPreview() {
    val airports = listOfNotNull(
        AirportDb.parseLine(
            "KSFO\tSan Francisco International Airport\t37.6198\t-122.3748\t13\tL\tSFO\t" +
                "APP=128.325 ATIS=113.7 CLD=118.2 DEP=120.9 GND=121.8 TWR=120.5",
        ),
        AirportDb.parseLine("KOAK\tMetropolitan Oakland International Airport\t37.7213\t-122.2207\t9\tL\tOAK\tATIS=128.5 TWR=118.3"),
    )
    val input = AtcInput(
        airports = airports,
        location = Observer(37.563, -122.3255),
        selected = airports.first(),
        weather = AtcWeather("KSFO", Metar.parse("KSFO 120656Z 29012KT 10SM FEW008 12/M01 A3002"), fetchedAt = Instant.now()),
    )
    TerminalTheme { AtcScreen(input, Instant.now(), initialTab = AtcTab.FREQ) }
}
