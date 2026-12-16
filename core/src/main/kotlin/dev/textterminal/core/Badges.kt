package dev.textterminal.core

/**
 * Notification counts for the app list: the red number on the right of an
 * app's line.
 *
 * Counting follows Android's own launcher badges: each notification counts
 * as its `number` if the app set one, otherwise as 1. Ongoing notifications
 * (music, navigation, foreground services such as the sigview log) are not
 * counted, nor are notifications on a channel where the user turned the dot
 * off. A group's summary is left out while the group has other notifications,
 * so a chat app with three conversations shows 3, not 4.
 */
object Badges {
    /** What the launcher needs to know about one posted notification. */
    data class Posted(
        val packageName: String,
        /** Android's group key, or null when the notification is not grouped. */
        val group: String? = null,
        val isGroupSummary: Boolean = false,
        val ongoing: Boolean = false,
        /** Notification.number; 0 when the app didn't set one. */
        val number: Int = 0,
        /** False when the user switched off the notification dot for its channel. */
        val canShowBadge: Boolean = true,
    )

    /** Package name to count; packages with nothing to show are left out. */
    fun count(posted: List<Posted>): Map<String, Int> {
        val shown = posted.filter { !it.ongoing && it.canShowBadge }
        val groupsWithChildren = shown.filter { !it.isGroupSummary && it.group != null }.map { it.group }.toSet()
        return shown
            .filterNot { it.isGroupSummary && it.group in groupsWithChildren }
            .groupBy { it.packageName }
            .mapValues { (_, list) -> list.sumOf { if (it.number > 0) it.number else 1 } }
            .filterValues { it > 0 }
    }

    /** The text shown on the app's line: `3`, `99+`, or null for nothing. */
    fun label(count: Int?): String? = when {
        count == null || count <= 0 -> null
        count > 99 -> "99+"
        else -> count.toString()
    }

    /** The badge for one app line; apps share their package's count. */
    fun forApp(counts: Map<String, Int>, app: AppEntry): String? = label(counts[app.packageName])
}
