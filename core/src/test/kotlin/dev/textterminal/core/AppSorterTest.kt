package dev.textterminal.core

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class AppSorterTest {
    private fun app(label: String, pkg: String = "pkg.$label", activity: String = "Main") =
        AppEntry(label, pkg, activity)

    private fun labels(apps: List<AppEntry>) = apps.map { it.label }

    @Test
    fun sortsAlphabeticallyIgnoringCase() {
        val sorted = AppSorter.sort(listOf(app("zoom"), app("Camera"), app("browser")), Locale.US)
        assertEquals(listOf("browser", "Camera", "zoom"), labels(sorted))
    }

    @Test
    fun accentedLettersSortWithTheirBaseLetter() {
        val sorted = AppSorter.sort(listOf(app("Bank"), app("Ärzte"), app("Alarm")), Locale.GERMANY)
        assertEquals(listOf("Alarm", "Ärzte", "Bank"), labels(sorted))
    }

    @Test
    fun trimsWhitespaceFromLabels() {
        val sorted = AppSorter.sort(listOf(app("  Maps "), app("Clock")), Locale.US)
        assertEquals(listOf("Clock", "Maps"), labels(sorted))
    }

    @Test
    fun duplicateLabelsKeepAStableOrderByPackage() {
        val sorted = AppSorter.sort(
            listOf(app("Notes", pkg = "com.b"), app("Notes", pkg = "com.a")),
            Locale.US,
        )
        assertEquals(listOf("com.a", "com.b"), sorted.map { it.packageName })
    }

    @Test
    fun emptyListStaysEmpty() {
        assertEquals(emptyList(), AppSorter.sort(emptyList(), Locale.US))
    }
}
