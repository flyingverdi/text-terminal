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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.LocalNet
import dev.textterminal.core.NetFormat
import dev.textterminal.core.NetLine
import dev.textterminal.core.NetPart
import dev.textterminal.core.NetTab
import dev.textterminal.core.PingEvent
import dev.textterminal.core.PingRun
import dev.textterminal.core.PublicIp
import dev.textterminal.launcher.NetState

object NetTags {
    const val SCREEN = "net"
    const val LIST = "net_list"
    const val HOST = "net_host"
    const val ACTION = "net_action"
    fun tab(tab: NetTab) = "net_tab:${tab.title}"
}

/** Same size as Signal Viewer: a [NetFormat.WIDTH]-character line fits the Jelly Star. */
private val NetText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

private fun levelColor(level: Int): Color = when (level) {
    4, 3 -> Gotham.green
    2 -> Gotham.yellow
    1 -> Gotham.orange
    else -> Gotham.red
}

/** A number standing on its own (not part of an address): the line's time. */
private val lonelyNumber = Regex("""(?<=\s)\d+(\.\d+)?(?=\s|$)""")

/** [line] with its `#` bar, or else its last lone number, coloured by [NetLine.level]. */
private fun colored(line: NetLine): AnnotatedString {
    val level = line.level ?: return AnnotatedString(line.text)
    val style = SpanStyle(color = levelColor(level))
    return buildAnnotatedString {
        append(line.text)
        val bars = Regex("#+").findAll(line.text).toList()
        if (bars.isNotEmpty()) {
            bars.forEach { addStyle(style, it.range.first, it.range.last + 1) }
        } else {
            lonelyNumber.findAll(line.text).lastOrNull()?.let { addStyle(style, it.range.first, it.range.last + 1) }
        }
    }
}

/**
 * The Network Tools side app. Stateless: [state] comes from the view model,
 * so tests drive it with a fake [NetState].
 */
@Composable
fun NetScreen(
    state: NetState,
    onTab: (NetTab) -> Unit = {},
    onHost: (String) -> Unit = {},
    onRun: (NetTab) -> Unit = {},
    onStop: (NetTab) -> Unit = {},
) {
    val tab = state.tab
    val running = state.running(tab)
    val lines = when (tab) {
        NetTab.IP -> NetFormat.ip(state.local, state.public)
        NetTab.PING -> NetFormat.ping(state.ping)
        NetTab.TRACE -> NetFormat.trace(state.trace)
        NetTab.DNS -> NetFormat.dns(state.dns)
        NetTab.LAN -> NetFormat.lan(state.lan)
    }
    val focus = LocalFocusManager.current

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(NetTags.SCREEN),
    ) {
        Text("$ nettools", style = NetText, color = Gotham.foregroundBright)
        Row(Modifier.padding(vertical = 6.dp)) {
            NetTab.entries.forEach { t ->
                val selected = t == tab
                Text(
                    if (selected) "[${t.title}]" else " ${t.title} ",
                    style = NetText,
                    color = if (selected) Gotham.cyan else Gotham.foregroundDim,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clickable { onTab(t) }.testTag(NetTags.tab(t)),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tab.takesHost) {
                Text("host> ", style = NetText, color = Gotham.green)
                BasicTextField(
                    value = state.host,
                    onValueChange = onHost,
                    textStyle = NetText.copy(color = Gotham.foregroundBright),
                    cursorBrush = SolidColor(Gotham.green),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { focus.clearFocus(); onRun(tab) }),
                    modifier = Modifier.weight(1f).testTag(NetTags.HOST),
                )
            } else {
                Text("", style = NetText, modifier = Modifier.weight(1f))
            }
            val action = when {
                running && tab != NetTab.IP -> "[stop]"
                tab == NetTab.IP -> "[refresh]"
                tab == NetTab.LAN -> "[scan]"
                else -> "[go]"
            }
            Text(
                action,
                style = NetText,
                color = if (running && tab != NetTab.IP) Gotham.orange else Gotham.cyan,
                modifier = Modifier
                    .clickable {
                        focus.clearFocus()
                        if (running && tab != NetTab.IP) onStop(tab) else onRun(tab)
                    }
                    .padding(start = 6.dp)
                    .testTag(NetTags.ACTION),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().testTag(NetTags.LIST)) {
            items(lines) { line ->
                Text(
                    colored(line),
                    style = NetText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == NetLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        NetLine.Kind.HEADER -> Gotham.cyan
                        NetLine.Kind.COLUMNS -> Gotham.magenta
                        NetLine.Kind.STAT -> Gotham.foregroundBright
                        NetLine.Kind.ACTIVE -> Gotham.green
                        NetLine.Kind.ROW -> Gotham.foreground
                        NetLine.Kind.DIM -> Gotham.foregroundDim
                        NetLine.Kind.BAD -> Gotham.red
                        NetLine.Kind.PROBLEM -> Gotham.orange
                    },
                )
            }
        }
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun NetScreenPreview() {
    TerminalTheme {
        NetScreen(
            NetState(
                tab = NetTab.PING,
                local = NetPart(LocalNet("wifi", "wlan0", "192.168.1.23", 24, gateway = "192.168.1.1", dns = listOf("192.168.1.1"))),
                public = NetPart(PublicIp("203.0.113.5", org = "AS64500 Example ISP")),
                ping = PingRun(
                    "1.1.1.1",
                    listOf(PingEvent.Reply(1, "1.1.1.1", 57, 12.3), PingEvent.Reply(2, "1.1.1.1", 57, 48.0)),
                    sent = 3,
                ),
            ),
        )
    }
}
