package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class LetterAccentTest {
    @Test
    fun sameFirstLetterSharesASlot() {
        assertEquals(LetterAccent.slot("Camera", 5), LetterAccent.slot("calculator", 5))
    }

    @Test
    fun neighbouringLettersDiffer() {
        assertNotEquals(LetterAccent.slot("Bank", 5), LetterAccent.slot("Camera", 5))
    }

    @Test
    fun slotsWrapAround() {
        assertEquals(0, LetterAccent.slot("Apple", 5))
        assertEquals(0, LetterAccent.slot("Files", 5))
    }

    @Test
    fun accentedLettersUseTheirBaseLetter() {
        assertEquals(LetterAccent.slot("Arzte", 5), LetterAccent.slot("Ärzte", 5))
    }

    @Test
    fun digitsAndBlankLabelsUseSlotZero() {
        assertEquals(0, LetterAccent.slot("1Password", 5))
        assertEquals(0, LetterAccent.slot("", 5))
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
