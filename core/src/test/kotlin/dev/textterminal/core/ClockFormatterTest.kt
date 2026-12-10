package dev.textterminal.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ClockFormatterTest {
    @Test
    fun usesTwelveHourTimeWithPm() {
        assertEquals("11:07 PM", ClockFormatter.time(LocalDateTime.of(2026, 12, 9, 23, 7)))
    }

    @Test
    fun midnightIsTwelveAm() {
        assertEquals("12:00 AM", ClockFormatter.time(LocalDateTime.of(2026, 1, 1, 0, 0)))
    }

    @Test
    fun noonIsTwelvePm() {
        assertEquals("12:00 PM", ClockFormatter.time(LocalDateTime.of(2026, 1, 1, 12, 0)))
    }

    @Test
    fun padsSingleDigitHoursSoTheClockKeepsItsWidth() {
        assertEquals("08:05 AM", ClockFormatter.time(LocalDateTime.of(2026, 1, 1, 8, 5)))
    }

    @Test
    fun formatsDateAsMonthDayYear() {
        assertEquals("03/04/2026", ClockFormatter.date(LocalDateTime.of(2026, 3, 4, 12, 0)))
    }

    @Test
    fun buildsStatusLine() {
        assertEquals("[11:07 PM] 12/09/2026", ClockFormatter.statusLine(LocalDateTime.of(2026, 12, 9, 23, 7)))
    }
}
