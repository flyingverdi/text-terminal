package dev.textterminal.launcher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.textterminal.launcher.ui.LauncherRoute
import dev.textterminal.launcher.ui.TerminalTheme

class MainActivity : ComponentActivity() {
    private val viewModel: LauncherViewModel by viewModels {
        viewModelFactory {
            initializer { LauncherViewModel(LauncherAppsSource(applicationContext)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TerminalTheme {
                LauncherRoute(viewModel, now = rememberMinuteClock())
            }
        }
    }

    // Pressing Home while already on the home screen clears the prompt and output.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.reset()
    }
}
