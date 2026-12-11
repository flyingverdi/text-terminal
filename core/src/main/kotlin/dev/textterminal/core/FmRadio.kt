package dev.textterminal.core

/**
 * The `fm` command's side of the phone's FM radio.
 *
 * Android has no public FM API: on the Jelly Star (MediaTek) only the
 * built-in FM Radio app can reach the tuner, because it runs as a system app
 * with access to the FM chip. So `fm` checks for an antenna (the FM chip uses
 * the wired headphone cable) and opens that app.
 */
object FmRadio {
    /** Packages of the FM apps MediaTek, Qualcomm and Unisoc phones ship. */
    val KNOWN_PACKAGES = listOf(
        "com.android.fmradio",
        "com.mediatek.fmradio",
        "com.caf.fmradio",
        "com.sprd.fmradio",
        "com.unisoc.fmradio",
    )

    private val labels = listOf("fm radio", "fm", "radio")

    /** The FM radio app among [apps]: a known package first, then by label. */
    fun pickApp(apps: List<AppEntry>): AppEntry? =
        KNOWN_PACKAGES.firstNotNullOfOrNull { pkg -> apps.firstOrNull { it.packageName == pkg } }
            ?: labels.firstNotNullOfOrNull { l -> apps.firstOrNull { it.label.trim().equals(l, ignoreCase = true) } }
            ?: apps.firstOrNull { it.label.contains("fm radio", ignoreCase = true) }
}
