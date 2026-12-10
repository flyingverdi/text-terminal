package dev.textterminal.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ClockFormatterTest {
    @Test
    fun usesTwentyFourHourTime() {
        assertEquals("23:07", ClockFormatter.time(LocalDateTime.of(2026, 12, 9, 23, 7)))
    }

    @Test
    fun padsMidnightAndMorningHours() {
        assertEquals("00:00", ClockFormatter.time(LocalDateTime.of(2026, 1, 1, 0, 0)))
        assertEquals("08:05", ClockFormatter.time(LocalDateTime.of(2026, 1, 1, 8, 5)))
    }

    @Test
    fun formatsDateAsMonthDayYear() {
        assertEquals("03/04/2026", ClockFormatter.date(LocalDateTime.of(2026, 3, 4, 12, 0)))
    }

    @Test
    fun buildsStatusLine() {
        assertEquals("[23:07] 12/09/2026", ClockFormatter.statusLine(LocalDateTime.of(2026, 12, 9, 23, 7)))
    }
}
