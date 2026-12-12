package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.NfcState
import dev.textterminal.core.NfcStatus
import dev.textterminal.launcher.ui.NfcScreen
import dev.textterminal.launcher.ui.TerminalTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * NFC Reader (`nfcview`): tap a card or tag to see its type, ID and data.
 * Listens in reader mode only while visible, so tags tapped here don't open
 * other apps, and nothing listens once it is closed.
 */
class NfcActivity : ComponentActivity(), NfcAdapter.ReaderCallback {
    private val state = MutableStateFlow(NfcState())
    private var adapter: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = NfcAdapter.getDefaultAdapter(this)
        setContent {
            TerminalTheme {
                val s by state.collectAsStateWithLifecycle()
                NfcScreen(s, onProblemTap = ::openNfcSettings)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back from settings lands here, so the status is always fresh.
        val nfc = adapter
        val status = when {
            nfc == null -> NfcStatus.MISSING
            !nfc.isEnabled -> NfcStatus.OFF
            else -> NfcStatus.READY
        }
        state.update { it.copy(status = status) }
        if (status == NfcStatus.READY) {
            val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
            nfc?.enableReaderMode(this, this, READER_FLAGS, extras)
        }
    }

    override fun onPause() {
        adapter?.disableReaderMode(this)
        super.onPause()
    }

    /** Called on the NFC thread, which is where the blocking reads belong. */
    override fun onTagDiscovered(tag: Tag) {
        state.update { it.copy(status = NfcStatus.READING) }
        val info = TagReader.read(tag)
        state.update { NfcState(NfcStatus.READY, info, it.count + 1) }
    }

    private fun openNfcSettings() {
        if (state.value.status != NfcStatus.OFF) return
        try {
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
    }

    companion object {
        private const val READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE

        fun intent(context: Context): Intent = Intent(context, NfcActivity::class.java)
    }
}
