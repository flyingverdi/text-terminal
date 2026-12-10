package dev.textterminal.core

import java.text.Collator
import java.util.Locale

/**
 * Sorts apps alphabetically by their visible label.
 *
 * Uses a locale-aware [Collator] so "Ärzte" sorts with "A" and case does not
 * matter. Ties fall back to the package name so the order is always stable.
 */
object AppSorter {
    fun sort(apps: Collection<AppEntry>, locale: Locale = Locale.getDefault()): List<AppEntry> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        return apps
            .map { it.copy(label = it.label.trim()) }
            .sortedWith(
                compareBy<AppEntry, String>(collator) { it.label }
                    .thenBy { it.packageName }
                    .thenBy { it.activityName },
            )
    }
}
