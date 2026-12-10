package dev.textterminal.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import dev.textterminal.core.AppEntry
import dev.textterminal.core.LauncherActions

/** Where the launcher gets its app list from, and how it acts on apps. Swapped for a fake in tests. */
interface AppSource : LauncherActions {
    fun load(): List<AppEntry>

    /** Calls [onChange] when apps are installed, removed or updated. Returns an unsubscribe function. */
    fun watch(onChange: () -> Unit): () -> Unit
}

/**
 * Reads apps through [LauncherApps], the system API meant for home screens.
 * Change events are pushed by the system, so nothing polls in the background.
 */
class LauncherAppsSource(private val context: Context) : AppSource {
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
                    removable = it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0,
                )
            }

    override fun launch(app: AppEntry) {
        launcherApps.startMainActivity(ComponentName(app.packageName, app.activityName), user, null, null)
    }

    /** Opens Android's own uninstall confirmation. Needs REQUEST_DELETE_PACKAGES. */
    override fun uninstall(app: AppEntry) {
        start(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.packageName, null)))
    }

    override fun showInfo(app: AppEntry) {
        start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null)))
    }

    override fun openSettings() {
        start(Intent(Settings.ACTION_SETTINGS))
    }

    private fun start(intent: Intent) {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
