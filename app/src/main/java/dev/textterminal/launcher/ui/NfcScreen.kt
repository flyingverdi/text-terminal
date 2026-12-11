package dev.textterminal.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.textterminal.core.MemoryRow
import dev.textterminal.core.NdefInfo
import dev.textterminal.core.NdefRecordData
import dev.textterminal.core.NfcFormat
import dev.textterminal.core.NfcLine
import dev.textterminal.core.NfcMemory
import dev.textterminal.core.NfcState
import dev.textterminal.core.NfcStatus
import dev.textterminal.core.NfcTag
import dev.textterminal.core.unhex

object NfcTags {
    const val SCREEN = "nfc"
    const val LIST = "nfc_list"
}

/** Same size as Signal Viewer, so an [NfcFormat.WIDTH]-character line fits the Jelly Star. */
private val NfcText = TerminalText.copy(fontSize = 13.sp, lineHeight = 17.sp)

/**
 * The NFC Reader screen: the reader's status and the last tag, as terminal
 * text. Stateless, so tests drive it with a fake [NfcState]. A tap on a
 * problem line (such as "NFC is off") calls [onProblemTap].
 */
@Composable
fun NfcScreen(state: NfcState, onProblemTap: () -> Unit = {}) {
    val lines = NfcFormat.lines(state)
    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(8.dp)
            .testTag(NfcTags.SCREEN),
    ) {
        Text("$ nfcview", style = NfcText, color = Gotham.foregroundBright, modifier = Modifier.padding(bottom = 6.dp))
        LazyColumn(Modifier.fillMaxWidth().testTag(NfcTags.LIST)) {
            items(lines) { line ->
                Text(
                    line.text,
                    style = NfcText,
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = if (line.kind == NfcLine.Kind.HEADER) FontWeight.Bold else FontWeight.Normal,
                    color = when (line.kind) {
                        NfcLine.Kind.HEADER -> Gotham.cyan
                        NfcLine.Kind.COLUMNS -> Gotham.magenta
                        NfcLine.Kind.STAT -> Gotham.foregroundBright
                        NfcLine.Kind.VALUE -> Gotham.green
                        NfcLine.Kind.ROW -> Gotham.foreground
                        NfcLine.Kind.DIM -> Gotham.foregroundDim
                        NfcLine.Kind.PROBLEM -> Gotham.orange
                    },
                    modifier = if (line.kind == NfcLine.Kind.PROBLEM) {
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
private fun NfcScreenPreview() {
    TerminalTheme {
        NfcScreen(
            NfcState(
                NfcStatus.READY,
                NfcTag(
                    uid = unhex("04A23B1C5D8000"),
                    techs = listOf("NfcA", "MifareUltralight", "Ndef"),
                    chip = "NTAG215",
                    details = listOf("atqa" to "0044", "sak" to "00"),
                    ndef = NdefInfo(
                        "org.nfcforum.ndef.type2", 496, true, true,
                        listOf(NdefRecordData(1, "U".toByteArray(), ByteArray(0), byteArrayOf(4) + "example.com".toByteArray())),
                    ),
                    memory = NfcMemory("page", listOf(MemoryRow(0, unhex("04A23B95")), MemoryRow(4, unhex("032DD101")))),
                ),
                count = 1,
            ),
        )
    }
}
