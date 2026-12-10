package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AppFilterTest {
    private val apps = listOf("Calculator", "Calendar", "Camera", "Google Calendar", "Maps")
        .map { AppEntry(it, "pkg.$it", "Main") }

    private fun labels(q: String) = AppFilter.filter(apps, q).map { it.label }

    @Test
    fun blankQueryReturnsEverything() {
        assertEquals(apps.map { it.label }, labels("  "))
    }

    @Test
    fun prefixMatchesComeBeforeContainsMatches() {
        assertEquals(listOf("Calendar", "Google Calendar"), labels("calen"))
    }

    @Test
    fun matchingIgnoresCase() {
        assertEquals(listOf("Maps"), labels("MAP"))
    }

    @Test
    fun noMatchGivesEmptyList() {
        assertEquals(emptyList(), labels("xyz"))
    }
}
