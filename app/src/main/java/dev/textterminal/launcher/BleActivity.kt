package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.launcher.ui.BleScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * BLE Scanner (`blescan`): nearby Bluetooth LE devices and a tracker
 * detector. Its own screen so Back returns to the prompt and the radio only
 * scans while it is visible: the scan starts in [onStart] and stops in [onStop].
 */
class BleActivity : ComponentActivity() {
    private lateinit var scanner: BleScanner

    /** After a "don't ask again", the next tap opens the app's settings instead. */
    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = missing().isNotEmpty() && missing().none { p -> shouldShowRequestPermissionRationale(p) }
        scanner.restart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanner = BleScanner(applicationContext)
        val trackersOnly = intent.getBooleanExtra(EXTRA_TRACKERS, false)
        if (savedInstanceState == null && missing().isNotEmpty()) ask.launch(missing())
        setContent {
            TerminalTheme {
                val snapshot by scanner.snapshot.collectAsStateWithLifecycle()
                BleScreen(snapshot, initialTrackersOnly = trackersOnly, onProblemTap = ::fixProblem)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        scanner.start()
    }

    override fun onStop() {
        scanner.stop()
        super.onStop()
    }

    private fun missing(): Array<String> =
        BleScanner.PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

    private fun fixProblem() {
        when {
            missing().isNotEmpty() && openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            missing().isNotEmpty() -> ask.launch(missing())
            // Turning Bluetooth on from an app needs BLUETOOTH_CONNECT, so open its settings instead.
            scanner.snapshot.value.problem?.startsWith("bluetooth is off") == true ->
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            else -> scanner.restart()
        }
    }

    companion object {
        private const val EXTRA_TRACKERS = "trackers"

        fun intent(context: Context, trackersOnly: Boolean): Intent =
            Intent(context, BleActivity::class.java).putExtra(EXTRA_TRACKERS, trackersOnly)
    }
}
