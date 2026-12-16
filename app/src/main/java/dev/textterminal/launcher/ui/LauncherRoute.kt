package dev.textterminal.launcher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.Stopwatch
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.AppEntry
import dev.textterminal.launcher.LauncherViewModel
import dev.textterminal.launcher.NotificationCounter
import java.time.LocalDateTime

/** Connects [LauncherScreen] to the view model. Used by the activity and by UI tests. */
@Composable
fun LauncherRoute(
    viewModel: LauncherViewModel,
    now: LocalDateTime,
    onLongPress: ((AppEntry) -> Unit)? = null,
    onRequestLocation: () -> Unit = {},
) {
    val context = LocalContext.current
    val apps by viewModel.visibleApps.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val calcPreview by viewModel.calcPreview.collectAsStateWithLifecycle()
    val output by viewModel.output.collectAsStateWithLifecycle()
    val stopwatch by viewModel.stopwatch.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val hack by viewModel.hack.collectAsStateWithLifecycle()
    val remote by viewModel.remote.collectAsStateWithLifecycle()
    val heli by viewModel.heli.collectAsStateWithLifecycle()
    val badges by NotificationCounter.badges.collectAsStateWithLifecycle()

    // While the stopwatch runs and the screen is visible, redraw once a second.
    var tick by remember { mutableLongStateOf(viewModel.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stopwatch.isRunning, lifecycle) {
        tick = viewModel.now()
        if (!stopwatch.isRunning) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                tick = viewModel.now()
                delay(1000 - stopwatch.elapsed(tick) % 1000)
            }
        }
    }
    val stopwatchLine = if (stopwatch.isReset) {
        null
    } else {
        "sw " + Stopwatch.formatShort(stopwatch.elapsed(tick)) + if (stopwatch.isRunning) "" else " (stopped)"
    }

    // Weather: check when the home screen appears and every half hour while it
    // stays visible. The view model skips the fetch if the last one is recent.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshWeather()
                delay(LauncherViewModel.WEATHER_MAX_AGE_MINUTES * 60_000)
            }
        }
    }

    Box {
        LauncherScreen(
            apps = apps,
            badges = badges,
            query = query,
            output = output,
            now = now,
            stopwatchLine = stopwatchLine,
            calcPreview = calcPreview,
            weather = weather,
            onWeatherTap = {
                if (weather.problem == LauncherViewModel.NEEDS_LOCATION) onRequestLocation() else viewModel.refreshWeather(force = true)
            },
            onQueryChange = viewModel::type,
            onSubmit = viewModel::submit,
            onAppTap = viewModel::tap,
            onLongPress = onLongPress ?: { context.openAppInfo(it) },
        )

        // `hack` covers the whole screen until it is tapped away or Back is pressed.
        hack?.let { HackScreen(it, onExit = viewModel::endHack) }

        // `ir <remote>` shows its buttons until Back or [exit].
        remote?.let { IrRemoteScreen(it.remote, it.status, onPress = viewModel::pressIr, onExit = viewModel::closeRemote) }

        // `ir heli` streams stick positions to a Syma S107G while it shows.
        heli?.let { HeliScreen(it, onSend = viewModel::sendHeli, onExit = viewModel::closeHeli) }
    }
}

private fun Context.openAppInfo(app: AppEntry) {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
