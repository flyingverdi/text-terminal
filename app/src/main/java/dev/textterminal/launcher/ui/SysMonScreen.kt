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
import dev.textterminal.core.BatteryInfo
import dev.textterminal.core.ChargeStatus
import dev.textterminal.core.CpuCore
import dev.textterminal.core.MemInfo
import dev.textterminal.core.StorageVol
import dev.textterminal.core.SysFormat
import dev.textterminal.core.SysInfo
import dev.textterminal.core.SysLine
import dev.textterminal.core.SysPart
import dev.textterminal.core.SysSection
import dev.textterminal.core.SysSnapshot

object SysMonTags {
    const val SCREEN = "sysmon"
    const val LIST = "sysmon_list"
    fun tab(section: SysSection?) = "sysmon_tab:${section?.title ?: "all"}"
}

/** Same size as Signal Viewer, so a [SysFormat.WIDTH]-character line fits the Jelly Star. */
private val SysText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/** Calm green to busy red, for levels 0 to 4. */
private fun levelColor(level: Int): Color = when (level) {
    0, 1 -> Gotham.green
    2 -> Gotham.yellow
    3 -> Gotham.orange
    else -> Gotham.red
}

/** [line] with its `#` bar coloured by how busy, full or hot it is. */
private fun colored(line: SysLine): AnnotatedString {
    val level = line.level ?: return AnnotatedString(line.text)
    return buildAnnotatedString {
        append(line.text)
        Regex("#+").findAll(line.text).forEach { addStyle(SpanStyle(color = levelColor(level)), it.range.first, it.range.last + 1) }
    }
}

/**
 * System Monitor: a `top`-style view of the phone, as terminal text.
 * Stateless apart from the chosen tab, so tests drive it with a fake
 * [SysSnapshot].
 */
@Composable
fun SysMonScreen(snapshot: SysSnapshot, initialSection: SysSection? = null) {
    var section by rememberSaveable { mutableStateOf(initialSection) }
    val lines = SysFormat.lines(snapshot, section?.let { setOf(it) } ?: SysSection.entries.toSet())
    val tabs = listOf<SysSection?>(null) + SysSection.entries

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(SysMonTags.SCREEN),
    ) {
        Text("$ sysmon", style = SysText, color = Gotham.foregroundBright)
        // `[all] cpu mem disk temp batt`: the brackets sit in the gaps, so all six fit in 28 characters.
        Row(Modifier.padding(vertical = 6.dp)) {
            tabs.forEachIndexed { i, s ->
                val selected = s == section
                val before = when {
                    selected -> "["
                    i > 0 && tabs[i - 1] == section -> "]"
                    i == 0 -> ""
                    else -> " "
                }
                val after = when {
                    i == tabs.lastIndex && selected -> "]"
                    else -> ""
                }
                Text(
                    "$before${s?.title ?: "all"}$after",
                    style = SysText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { section = s }
                        .testTag(SysMonTags.tab(s)),
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(SysMonTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                Text(
                    colored(line),
                    style = SysText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == SysLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        SysLine.Kind.HEADER -> Gotham.cyan
                        SysLine.Kind.STAT -> Gotham.foregroundBright
                        SysLine.Kind.ROW -> Gotham.foreground
                        SysLine.Kind.DIM -> Gotham.foregroundDim
                        SysLine.Kind.GOOD -> Gotham.green
                        SysLine.Kind.PROBLEM -> Gotham.orange
                    },
                )
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun SysMonScreenPreview() {
    val g = 1_073_741_824L
    TerminalTheme {
        SysMonScreen(
            SysSnapshot(
                info = SysInfo("Jelly Star", "13", "MT6789", "5.10.198", 90_000),
                cores = SysPart((0..7).map { CpuCore(it, curKhz = 500_000L + it * 200_000, maxKhz = 2_200_000) }),
                mem = SysPart(MemInfo(8 * g, 3 * g)),
                storage = SysPart(listOf(StorageVol("data", 256 * g, 180 * g))),
                thermalStatus = "none",
                battery = SysPart(BatteryInfo(76, ChargeStatus.DISCHARGING, currentRaw = -320_000, millivolts = 3950, celsius = 30.2)),
                cpuHistory = listOf(0.2, 0.4, 0.3, 0.8, 0.5),
            ),
        )
    }
}
