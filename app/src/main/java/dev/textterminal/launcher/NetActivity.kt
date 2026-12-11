package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.NetTab
import dev.textterminal.launcher.ui.NetScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * Network Tools (`nettools`): addresses, ping, traceroute, DNS and a LAN
 * scan. Its own screen and task, like Signal Viewer; ping and traceroute stop
 * when it is hidden.
 */
class NetActivity : ComponentActivity() {
    private val viewModel: NetViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            TerminalTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                NetScreen(
                    state = state,
                    onTab = viewModel::select,
                    onHost = viewModel::setHost,
                    onRun = viewModel::run,
                    onStop = viewModel::stop,
                )
            }
        }
    }

    /** `nettools ping x` typed while the app is already open reuses it. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    override fun onStop() {
        viewModel.pause()
        super.onStop()
    }

    private fun openFrom(intent: Intent) {
        val tab = intent.getStringExtra(EXTRA_TAB)?.let { name -> NetTab.entries.firstOrNull { it.name == name } }
        viewModel.open(tab, intent.getStringExtra(EXTRA_HOST))
    }

    companion object {
        private const val EXTRA_TAB = "tab"
        private const val EXTRA_HOST = "host"

        fun intent(context: Context, tab: NetTab?, host: String?): Intent =
            Intent(context, NetActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                tab?.let { putExtra(EXTRA_TAB, it.name) }
                host?.let { putExtra(EXTRA_HOST, it) }
            }
    }
}
