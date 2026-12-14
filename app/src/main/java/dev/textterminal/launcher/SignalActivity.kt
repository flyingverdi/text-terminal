package dev.textterminal.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.SignalSection
import dev.textterminal.launcher.ui.SignalScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * The `signal` side app. A separate screen so Back returns to the prompt and
 * so the radios are only listened to while it is visible: scanning starts in
 * [onStart] and stops in [onStop], unless the walk/drive log is recording.
 */
class SignalActivity : ComponentActivity() {
    private lateinit var scanner: SignalScanner
    private lateinit var compass: HeadingReader

    /** After a "don't ask again", the next tap on "allow access" opens the app's settings instead. */
    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = missing().none { p -> shouldShowRequestPermissionRationale(p) } && missing().isNotEmpty()
        scanner.restart()
    }

    /** Notifications only show the log's stop button; the log runs either way. */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startLog() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanner = SignalScanner.get(this)
        compass = HeadingReader(applicationContext)
        val section = intent.getStringExtra(EXTRA_SECTION)?.let { name -> SignalSection.entries.firstOrNull { it.name == name } }
        // Ask once when first opened; afterwards only when a section is tapped.
        if (savedInstanceState == null && missing().isNotEmpty()) ask.launch(missing())
        setContent {
            TerminalTheme {
                val snapshot by scanner.snapshot.collectAsStateWithLifecycle()
                val facing by compass.facing.collectAsStateWithLifecycle()
                // True north needs the local declination; once is enough, it barely changes.
                val lat = snapshot.fix?.latitude
                val lon = snapshot.fix?.longitude
                LaunchedEffect(lat != null && lon != null) {
                    if (lat != null && lon != null) compass.setPlace(lat, lon)
                }
                SignalScreen(snapshot, initialSection = section, facing = facing, onProblemTap = ::askAgain, onLogTap = ::toggleLog)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        scanner.acquire(SCANNER_USER)
        compass.start()
    }

    override fun onStop() {
        scanner.release(SCANNER_USER)
        compass.stop()
        super.onStop()
    }

    private fun toggleLog() {
        when {
            scanner.snapshot.value.log.recording -> startService(SignalLogService.stopIntent(this))
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED -> askAgain()
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !askedNotifications -> {
                askedNotifications = true // ask once; after that just log
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> startLog()
        }
    }

    private var askedNotifications = false

    private fun startLog() {
        startForegroundService(SignalLogService.startIntent(this))
    }

    private fun missing(): Array<String> =
        SignalScanner.PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

    private fun askAgain() {
        when {
            missing().isEmpty() -> scanner.restart()
            openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            else -> ask.launch(missing())
        }
    }

    companion object {
        private const val EXTRA_SECTION = "section"
        private const val SCANNER_USER = "screen"

        fun intent(context: Context, section: SignalSection?): Intent =
            Intent(context, SignalActivity::class.java).apply { section?.let { putExtra(EXTRA_SECTION, it.name) } }
    }
}
