package dev.textterminal.launcher

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.textterminal.launcher.ui.LauncherRoute
import dev.textterminal.launcher.ui.TerminalTheme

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
