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
import dev.textterminal.core.SignalSection
import dev.textterminal.launcher.ui.SignalScreen
import dev.textterminal.launcher.ui.TerminalTheme

/**
 * The `signal` side app. A separate screen so Back returns to the prompt and
 * so the radios are only listened to while it is visible: scanning starts in
 * [onStart] and stops in [onStop].
 */
class SignalActivity : ComponentActivity() {
    private lateinit var scanner: SignalScanner

    /** After a "don't ask again", the next tap on "allow access" opens the app's settings instead. */
    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = missing().none { p -> shouldShowRequestPermissionRationale(p) } && missing().isNotEmpty()
        scanner.restart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanner = SignalScanner(applicationContext)
        val section = intent.getStringExtra(EXTRA_SECTION)?.let { name -> SignalSection.entries.firstOrNull { it.name == name } }
        // Ask once when first opened; afterwards only when a section is tapped.
        if (savedInstanceState == null && missing().isNotEmpty()) ask.launch(missing())
        setContent {
            TerminalTheme {
                val snapshot by scanner.snapshot.collectAsStateWithLifecycle()
                SignalScreen(snapshot, initialSection = section, onProblemTap = ::askAgain)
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

        fun intent(context: Context, section: SignalSection?): Intent =
            Intent(context, SignalActivity::class.java).apply { section?.let { putExtra(EXTRA_SECTION, it.name) } }
    }
}
