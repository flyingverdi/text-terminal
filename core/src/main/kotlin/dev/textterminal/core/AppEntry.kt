package dev.textterminal.core

/**
 * One launchable app as the launcher sees it.
 *
 * [key] is unique per launcher activity (package + activity class), so two
 * activities from the same package can both be listed.
 */
data class AppEntry(
    val label: String,
    val packageName: String,
    val activityName: String,
) {
    val key: String get() = "$packageName/$activityName"
}
