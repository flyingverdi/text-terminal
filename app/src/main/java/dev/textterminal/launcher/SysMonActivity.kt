package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.SysHistory
import dev.textterminal.core.SysSection
import dev.textterminal.core.SysSnapshot
import dev.textterminal.launcher.ui.SysMonScreen
import dev.textterminal.launcher.ui.TerminalTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * System Monitor (`sysmon`): CPU, memory, storage, temperatures and battery,
 * refreshed every second, but only while the screen is visible.
 */
class SysMonActivity : ComponentActivity() {
    private val snapshot = MutableStateFlow(SysSnapshot())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sampler = SysMonSampler(applicationContext)
        val history = SysHistory()
        val section = intent.getStringExtra(EXTRA_SECTION)?.let { name -> SysSection.entries.firstOrNull { it.name == name } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    snapshot.value = history.add(withContext(Dispatchers.IO) { sampler.sample() })
                    delay(REFRESH_MS)
                }
            }
        }
        setContent {
            TerminalTheme {
                val s by snapshot.collectAsStateWithLifecycle()
                SysMonScreen(s, initialSection = section)
            }
        }
    }

    companion object {
        private const val EXTRA_SECTION = "section"
        private const val REFRESH_MS = 1000L

        fun intent(context: Context, section: SysSection?): Intent =
            Intent(context, SysMonActivity::class.java).apply { section?.let { putExtra(EXTRA_SECTION, it.name) } }
    }
}
