package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LetterAccentTest {
    private fun slots(vararg labels: String, n: Int = 6) = LetterAccent.groupSlots(labels.toList(), n)

    @Test
    fun appsWithTheSameFirstLetterShareASlot() {
        assertEquals(listOf(0, 0, 1), slots("Calculator", "camera", "Drive"))
    }

    @Test
    fun slotsStepInOrderEvenWhenLettersAreSkipped() {
        assertEquals(listOf(0, 1, 2, 3), slots("Alarm", "Bank", "Gallery", "Zoom"))
    }

    @Test
    fun slotsWrapAroundAfterTheLastColour() {
        assertEquals(listOf(0, 1, 2, 0, 1), slots("A", "B", "C", "D", "E", n = 3))
    }

    @Test
    fun accentedLettersGroupWithTheirBaseLetter() {
        assertEquals(listOf(0, 0), slots("Alarm", "Ärzte"))
    }

    @Test
    fun digitsAndSymbolsFormOneGroup() {
        assertEquals(listOf(0, 0, 1), slots("1Password", "#Tag", "Maps"))
    }

    @Test
    fun emptyListGivesNoSlots() {
        assertEquals(emptyList(), slots())
    }
}

class MatchRangeTest {
    @Test
    fun findsMatchIgnoringCase() {
        assertEquals(7..14, matchRange("Google Calendar", "CALENDAR"))
    }

    @Test
    fun blankOrMissingQueryGivesNull() {
        assertNull(matchRange("Maps", " "))
        assertNull(matchRange("Maps", "xyz"))
    }
}
