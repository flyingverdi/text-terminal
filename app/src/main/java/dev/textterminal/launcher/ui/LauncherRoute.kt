package dev.textterminal.launcher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.textterminal.core.AppEntry
import dev.textterminal.launcher.LauncherViewModel
import java.time.LocalDateTime

/** Connects [LauncherScreen] to the view model. Used by the activity and by UI tests. */
@Composable
fun LauncherRoute(
    viewModel: LauncherViewModel,
    now: LocalDateTime,
    onLongPress: ((AppEntry) -> Unit)? = null,
) {
    val context = LocalContext.current
    val apps by viewModel.visibleApps.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val output by viewModel.output.collectAsStateWithLifecycle()
    LauncherScreen(
        apps = apps,
        query = query,
        output = output,
        now = now,
        onQueryChange = { viewModel.query.value = it },
        onSubmit = viewModel::submit,
        onAppTap = viewModel::tap,
        onLongPress = onLongPress ?: { context.openAppInfo(it) },
    )
}

private fun Context.openAppInfo(app: AppEntry) {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
