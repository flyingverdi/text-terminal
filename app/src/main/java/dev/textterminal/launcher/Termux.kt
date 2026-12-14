package dev.textterminal.launcher

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import dev.textterminal.core.GameLaunch
import dev.textterminal.core.TermuxGame

/**
 * Starts `play` games in Termux through its RUN_COMMAND service
 * (https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent).
 *
 * Needs, once: Termux from F-Droid or GitHub (the Play Store build is old),
 * opened once so it sets itself up; `allow-external-apps=true` in
 * ~/.termux/termux.properties; and the launcher allowed to "Run commands in
 * Termux environment", which Android asks for the first time a game starts.
 */
object Termux {
    const val PACKAGE = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val SERVICE = "com.termux.app.RunCommandService"
    private const val PREFIX = "/data/data/com.termux/files/usr"
    private const val HOME = "/data/data/com.termux/files/home"
    private const val FDROID_PAGE = "https://f-droid.org/packages/com.termux/"

    fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun play(context: Context, game: TermuxGame): GameLaunch {
        if (!installed(context)) {
            // F-Droid's page opens in the F-Droid app when it is installed, else the browser.
            tryStart(context, Intent(Intent.ACTION_VIEW, Uri.parse(FDROID_PAGE)))
            return GameLaunch.NO_TERMUX
        }
        if (!allowed(context)) return GameLaunch.NEEDS_PERMISSION
        val run = Intent("com.termux.RUN_COMMAND")
            .setClassName(PACKAGE, SERVICE)
            .putExtra("com.termux.RUN_COMMAND_PATH", "$PREFIX/bin/bash")
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", game.script))
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            // 0: open the new session in Termux's window.
            .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            .putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", game.name)
        try {
            try {
                context.startService(run)
            } catch (e: IllegalStateException) {
                // Not allowed to start a background service right now; Termux goes foreground itself.
                context.startForegroundService(run)
            }
        } catch (e: SecurityException) {
            return GameLaunch.NEEDS_PERMISSION
        }
        // Termux can't open its own window from the background on Android 10+
        // unless it may draw over other apps, so the launcher brings it up.
        context.packageManager.getLaunchIntentForPackage(PACKAGE)?.let { tryStart(context, it) }
        return GameLaunch.STARTED
    }

    private fun tryStart(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            // Nothing can show it; the prompt still says what is missing.
        }
    }
}
