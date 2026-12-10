package dev.textterminal.core

/**
 * Filters the app list for the type-to-search prompt.
 *
 * Apps whose label starts with the query come first, then apps that contain it
 * anywhere. The input order (already alphabetical) is kept within each group.
 */
object AppFilter {
    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim()
        if (q.isEmpty()) return apps
        val prefix = apps.filter { it.label.startsWith(q, ignoreCase = true) }
        val contains = apps.filter {
            !it.label.startsWith(q, ignoreCase = true) && it.label.contains(q, ignoreCase = true)
        }
        return prefix + contains
    }
}

/** Where [query] appears in [label] (case-insensitive), for highlighting; null if absent or blank. */
fun matchRange(label: String, query: String): IntRange? {
    val q = query.trim()
    if (q.isEmpty()) return null
    val start = label.indexOf(q, ignoreCase = true)
    return if (start < 0) null else start until start + q.length
}
