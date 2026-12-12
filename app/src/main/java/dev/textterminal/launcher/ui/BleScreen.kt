package dev.textterminal.launcher.ui

import androidx.activity.compose.BackHandler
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
import dev.textterminal.core.BleAdvert
import dev.textterminal.core.BleDevice
import dev.textterminal.core.BleFormat
import dev.textterminal.core.BleLine
import dev.textterminal.core.BleSnapshot

object BleTags {
    const val SCREEN = "ble"
    const val LIST = "ble_list"
    const val TAB_ALL = "ble_tab:all"
    const val TAB_TRACKERS = "ble_tab:trackers"
}

/** Same size as Signal Viewer, so a [BleFormat.WIDTH]-character line fits the Jelly Star. */
private val BleText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

private fun levelColor(level: Int): Color = when (level) {
    4, 3 -> Gotham.green
    2 -> Gotham.yellow
    1 -> Gotham.orange
    else -> Gotham.red
}

private val dbmToken = Regex("-\\d+")

/** [line] with its `#` bar and its first dBm figure coloured by strength. */
private fun colored(line: BleLine): AnnotatedString {
    val level = line.level ?: return AnnotatedString(line.text)
    val style = SpanStyle(color = levelColor(level))
    return buildAnnotatedString {
        append(line.text)
        Regex("#+").findAll(line.text).forEach { addStyle(style, it.range.first, it.range.last + 1) }
        dbmToken.find(line.text)?.let { addStyle(style, it.range.first, it.range.last + 1) }
    }
}

/**
 * The BLE Scanner side app. Stateless apart from the tab and the device
 * being looked at, so tests drive it with a fake [BleSnapshot]. Tapping a
 * device opens its details; Back or `< back` returns to the list. A tap on a
 * problem line (such as "allow nearby devices") calls [onProblemTap].
 */
@Composable
fun BleScreen(
    snapshot: BleSnapshot,
    initialTrackersOnly: Boolean = false,
    onProblemTap: () -> Unit = {},
) {
    var trackersOnly by rememberSaveable { mutableStateOf(initialTrackersOnly) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val device = selected?.let { a -> snapshot.devices.firstOrNull { it.address == a } }
    val lines = if (device != null) BleFormat.detail(device, snapshot.nowMs) else BleFormat.list(snapshot, trackersOnly)

    BackHandler(enabled = device != null) { selected = null }

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(BleTags.SCREEN),
    ) {
        Text(if (trackersOnly) "$ blescan trackers" else "$ blescan", style = BleText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            listOf(false to BleTags.TAB_ALL, true to BleTags.TAB_TRACKERS).forEach { (trk, tag) ->
                val on = trk == trackersOnly && device == null
                val title = if (trk) "trackers" else "all"
                Text(
                    if (on) "[$title]" else " $title ",
                    style = BleText,
                    color = if (on) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable {
                            trackersOnly = trk
                            selected = null
                        }
                        .testTag(tag),
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(BleTags.LIST)) {
            itemsIndexed(lines) { _, line ->
                val onClick: (() -> Unit)? = when {
                    line.kind == BleLine.Kind.PROBLEM -> onProblemTap
                    line.kind == BleLine.Kind.BACK -> { { selected = null } }
                    device == null && line.address != null -> { { selected = line.address } }
                    else -> null
                }
                Text(
                    colored(line),
                    style = BleText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == BleLine.Kind.HEADER || line.kind == BleLine.Kind.WARN) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        BleLine.Kind.HEADER -> Gotham.cyan
                        BleLine.Kind.COLUMNS -> Gotham.magenta
                        BleLine.Kind.STAT -> Gotham.foregroundBright
                        BleLine.Kind.ROW -> Gotham.foreground
                        BleLine.Kind.DIM -> Gotham.foregroundDim
                        BleLine.Kind.TRACKER -> Gotham.yellow
                        BleLine.Kind.WARN -> Gotham.red
                        BleLine.Kind.PROBLEM -> Gotham.orange
                        BleLine.Kind.BACK -> Gotham.blue
                    },
                    modifier = if (onClick != null) Modifier.fillMaxWidth().clickable(onClick = onClick) else Modifier,
                )
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun BleScreenPreview() {
    val now = 15 * 60_000L
    val buds = BleAdvert(name = "Pixel Buds Pro", services = listOf("FE2C", "180F"))
    val tag = BleAdvert(manufacturer = mapOf(0x004C to listOf(0x12, 0x19) + List(25) { 0 }))
    TerminalTheme {
        BleScreen(
            BleSnapshot(
                devices = listOf(
                    BleDevice("00:11:22:33:44:55", -52, buds, firstSeenMs = now - 30_000, lastSeenMs = now),
                    BleDevice("D0:01:02:03:04:05", -61, tag, firstSeenMs = 0, lastSeenMs = now),
                ),
                nowMs = now,
            ),
        )
    }
}
