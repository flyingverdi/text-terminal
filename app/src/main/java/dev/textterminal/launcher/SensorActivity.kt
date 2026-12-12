package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.SensorSection
import dev.textterminal.launcher.ui.SensorScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * Sensor Viewer (`sensors`). Its own screen, like Signal Viewer, so Back
 * returns to the prompt. Sensors are read only while it is visible: from
 * [onStart] to [onStop]. No permissions are needed.
 */
class SensorActivity : ComponentActivity() {
    private lateinit var reader: SensorReader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reader = SensorReader(applicationContext)
        val section = intent.getStringExtra(EXTRA_SECTION)?.let { name -> SensorSection.entries.firstOrNull { it.name == name } }
        setContent {
            TerminalTheme {
                val snapshot by reader.snapshot.collectAsStateWithLifecycle()
                SensorScreen(snapshot, initialSection = section)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        reader.start()
    }

    override fun onStop() {
        reader.stop()
        super.onStop()
    }

    companion object {
        private const val EXTRA_SECTION = "section"

        fun intent(context: Context, section: SensorSection?): Intent =
            Intent(context, SensorActivity::class.java).apply { section?.let { putExtra(EXTRA_SECTION, it.name) } }
    }
}
