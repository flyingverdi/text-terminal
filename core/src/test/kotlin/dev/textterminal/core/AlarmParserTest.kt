package dev.textterminal.core

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlarmParserTest {
    @Test
    fun times() {
        assertEquals(6 to 30, AlarmParser.parseTime("6:30"))
        assertEquals(6 to 30, AlarmParser.parseTime("6:30am"))
        assertEquals(18 to 30, AlarmParser.parseTime("6:30PM"))
        assertEquals(18 to 30, AlarmParser.parseTime("18:30"))
        assertEquals(7 to 0, AlarmParser.parseTime("7am"))
        assertEquals(0 to 15, AlarmParser.parseTime("12:15am"))
        assertEquals(12 to 0, AlarmParser.parseTime("12pm"))
        assertEquals(6 to 30, AlarmParser.parseTime("630am"))
    }

    @Test
    fun badTimes() {
        assertNull(AlarmParser.parseTime("6"))
        assertNull(AlarmParser.parseTime("24:00"))
        assertNull(AlarmParser.parseTime("13pm"))
        assertNull(AlarmParser.parseTime("6:75"))
        assertNull(AlarmParser.parseTime("soon"))
    }

    @Test
    fun days() {
        assertEquals(setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), AlarmParser.parseDays("weekdays"))
        assertEquals(setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), AlarmParser.parseDays("mon-fri"))
        assertEquals(setOf(SATURDAY, SUNDAY), AlarmParser.parseDays("weekends"))
        assertEquals(setOf(MONDAY, WEDNESDAY, FRIDAY), AlarmParser.parseDays("mon,wed,fri"))
        assertEquals(setOf(SATURDAY, SUNDAY, MONDAY), AlarmParser.parseDays("sat-mon"))
        assertEquals(7, AlarmParser.parseDays("daily")?.size)
        assertEquals(setOf(SUNDAY), AlarmParser.parseDays("sunday"))
        assertNull(AlarmParser.parseDays("gym"))
        assertNull(AlarmParser.parseDays("sunrise"))
    }

    @Test
    fun setCommands() {
        assertEquals(Command.Alarm(AlarmAction.Set(AlarmSpec(7, 0))), CommandParser.parse("alarm 7am"))
        assertEquals(Command.Alarm(AlarmAction.Set(AlarmSpec(19, 0))), CommandParser.parse("alarm 7 pm"))
        assertEquals(
            Command.Alarm(AlarmAction.Set(AlarmSpec(21, 0, setOf(SATURDAY), "Gym bag"))),
            CommandParser.parse("alarm 9pm sat Gym bag"),
        )
        assertEquals(Command.Alarm(AlarmAction.Set(AlarmSpec(6, 0, label = "pills"))), CommandParser.parse("alarm 6:00 pills"))
    }

    @Test
    fun otherCommands() {
        assertEquals(Command.Alarm(AlarmAction.ShowNext), CommandParser.parse("alarm"))
        assertEquals(Command.Alarm(AlarmAction.List), CommandParser.parse("alarms list"))
        assertEquals(Command.Alarm(AlarmAction.Snooze), CommandParser.parse("alarm snooze"))
        assertEquals(Command.Alarm(AlarmAction.Off(AlarmTarget.Next)), CommandParser.parse("alarm off"))
        assertEquals(Command.Alarm(AlarmAction.Off(AlarmTarget.All)), CommandParser.parse("alarm off all"))
        assertEquals(Command.Alarm(AlarmAction.Off(AlarmTarget.At(18, 30))), CommandParser.parse("alarm off 6:30 pm"))
        assertEquals(Command.Alarm(AlarmAction.Off(AlarmTarget.Labeled("gym"))), CommandParser.parse("alarm off gym"))
        assertEquals(Command.Usage(AlarmParser.USAGE), CommandParser.parse("alarm whenever"))
    }

    @Test
    fun formatting() {
        assertEquals("6:30 AM", AlarmParser.formatTime(6, 30))
        assertEquals("mon wed fri", AlarmParser.formatDays(setOf(FRIDAY, MONDAY, WEDNESDAY)))
        assertEquals("weekdays", AlarmParser.formatDays(setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)))
    }

    @Test
    fun nextAlarmSaysTheDayBriefly() {
        val today = java.time.LocalDate.of(2026, 12, 8)
        fun at(day: Int, h: Int) = LocalDateTime.of(2026, 12, day, h, 30)
        assertEquals("6:30 AM today", AlarmParser.formatNext(at(8, 6), today))
        assertEquals("6:30 AM tmrw", AlarmParser.formatNext(at(9, 6), today))
        assertEquals("10:30 PM Mon", AlarmParser.formatNext(at(14, 22), today))
        assertEquals("10:30 PM 12/15", AlarmParser.formatNext(at(15, 22), today))
        assertTrue("next: ${AlarmParser.formatNext(at(15, 22), today)}".length <= PromptText.WIDTH)
    }
}
