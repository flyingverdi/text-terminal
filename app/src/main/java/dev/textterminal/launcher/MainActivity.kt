package dev.textterminal.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.textterminal.launcher.ui.LauncherScreen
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
                val apps by viewModel.visibleApps.collectAsStateWithLifecycle()
                val query by viewModel.query.collectAsStateWithLifecycle()
                LauncherScreen(
                    apps = apps,
                    query = query,
                    now = rememberMinuteClock(),
                    onQueryChange = { viewModel.query.value = it },
                    onLaunch = viewModel::launch,
                    onLongPress = { openAppInfo(it) },
                )
            }
        }
    }

    // Pressing Home while already on the home screen clears the search.
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        viewModel.query.value = ""
    }
}

