package dev.textterminal.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.launcher.ui.AudioScopeScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * The `scope` side app: a microphone spectrum analyser and dB meter. Its own
 * screen so Back returns to the prompt, and so the mic is only on while it is
 * visible: recording starts in [onStart] and stops in [onStop].
 */
class AudioScopeActivity : ComponentActivity() {
    private lateinit var meter: AudioMeter

    /** After a "don't ask again", the next tap on the problem line opens the app's settings instead. */
    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        openSettingsNext = !granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (granted) meter.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        meter = AudioMeter(applicationContext)
        // A meter is watched, not touched, so keep the screen on while it is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null && !granted()) ask.launch(Manifest.permission.RECORD_AUDIO)
        setContent {
            TerminalTheme {
                val state by meter.state.collectAsStateWithLifecycle()
                AudioScopeScreen(
                    state,
                    onHold = meter::toggleHold,
                    onReset = meter::reset,
                    onWeighting = meter::toggleWeighting,
                    onCalibrate = meter::calibrate,
                    onProblemTap = ::askAgain,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        meter.start()
    }

    override fun onStop() {
        meter.stop()
        super.onStop()
    }

    private fun granted() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askAgain() {
        when {
            granted() -> {
                meter.stop()
                meter.start()
            }
            openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            else -> ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, AudioScopeActivity::class.java)
    }
}
