package dev.textterminal.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import dev.textterminal.core.AppEntry

/** Where the launcher gets its app list from. Swapped for a fake in tests. */
interface AppSource {
    fun load(): List<AppEntry>
    fun launch(app: AppEntry)

    /** Calls [onChange] when apps are installed, removed or updated. Returns an unsubscribe function. */
    fun watch(onChange: () -> Unit): () -> Unit
}

/**
 * Reads apps through [LauncherApps], the system API meant for home screens.
 * Change events are pushed by the system, so nothing polls in the background.
 */
class LauncherAppsSource(context: Context) : AppSource {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user: UserHandle = Process.myUserHandle()
    private val ownPackage = context.packageName

    override fun load(): List<AppEntry> =
        launcherApps.getActivityList(null, user)
            .filter { it.applicationInfo.packageName != ownPackage }
            .map {
                AppEntry(
                    label = it.label.toString(),
                    packageName = it.componentName.packageName,
                    activityName = it.componentName.className,
                )
            }

    override fun launch(app: AppEntry) {
        launcherApps.startMainActivity(
            ComponentName(app.packageName, app.activityName),
            user,
            null,
            null,
        )
    }

    override fun watch(onChange: () -> Unit): () -> Unit {
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = onChange()
            override fun onPackageAdded(packageName: String, user: UserHandle) = onChange()
            override fun onPackageChanged(packageName: String, user: UserHandle) = onChange()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = onChange()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = onChange()
        }
        launcherApps.registerCallback(callback)
        return { launcherApps.unregisterCallback(callback) }
    }
}

/** Opens the system settings page for an app, used by long-press. */
fun Context.openAppInfo(app: AppEntry) {
    val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(android.net.Uri.fromParts("package", app.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
}
