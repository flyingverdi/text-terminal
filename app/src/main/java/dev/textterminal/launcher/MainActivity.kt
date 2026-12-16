package dev.textterminal.launcher

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.textterminal.launcher.ui.LauncherRoute
import dev.textterminal.launcher.ui.TerminalTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: LauncherViewModel by viewModels {
        viewModelFactory {
            initializer {
                LauncherViewModel(
                    LauncherAppsSource(applicationContext),
                    weatherSource = OpenMeteoWeatherSource(applicationContext),
                )
            }
        }
    }

    // Asked only when the user taps "weather: tap to allow".
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshWeather(force = true)
    }

    // Asked the first time a `play` game starts; once allowed, the game starts.
    // After "don't ask again" Android won't show the question, so the
    // launcher's app info opens, where Permissions has the switch.
    private val askTermux = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed && !shouldShowRequestPermissionRationale(Termux.PERMISSION)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        viewModel.termuxAnswered(allowed)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.askTermux.collect { askTermux.launch(Termux.PERMISSION) }
            }
        }
        if (savedInstanceState == null && intent.isIrRemote()) viewModel.openIrRemote()
        setContent {
            TerminalTheme {
                LauncherRoute(
                    viewModel,
                    now = rememberMinuteClock(),
                    onRequestLocation = { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                )
            }
        }
    }

    // If the launcher was updated, Android may not have bound the counter again yet.
    override fun onStart() {
        super.onStart()
        NotificationCounter.rebind(this)
    }

    // Pressing Home while already on the home screen clears the prompt and output.
    // The IR Remote app entry arrives here too, as an alias of this activity.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.isIrRemote()) viewModel.openIrRemote() else viewModel.reset()
    }

    private fun Intent.isIrRemote() = component?.className == IR_REMOTE_ALIAS

    companion object {
        /** The `IR Remote` activity-alias in the manifest. */
        const val IR_REMOTE_ALIAS = "dev.textterminal.launcher.IrRemoteApp"
    }
}
