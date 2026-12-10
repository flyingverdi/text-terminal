package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StopwatchTest {
    @Test
    fun countsWhileRunning() {
        val sw = Stopwatch().start(1_000)
        assertEquals(2_500, sw.elapsed(3_500))
    }

    @Test
    fun stopBanksTimeAndResumeAddsToIt() {
        val sw = Stopwatch().start(0).stop(4_000).start(10_000)
        assertEquals(5_000, sw.elapsed(11_000))
    }

    @Test
    fun stoppedTimeDoesNotGrow() {
        val sw = Stopwatch().start(0).stop(4_000)
        assertEquals(4_000, sw.elapsed(99_000))
        assertFalse(sw.isRunning)
    }

    @Test
    fun startingTwiceKeepsTheFirstStart() {
        assertEquals(Stopwatch().start(5), Stopwatch().start(5).start(9))
    }

    @Test
    fun lapsRecordSplitsOnlyWhileRunning() {
        val sw = Stopwatch().start(0).lap(1_000).lap(3_000).stop(4_000).lap(5_000)
        assertEquals(listOf(1_000L, 3_000L), sw.laps)
    }

    @Test
    fun resetClearsEverything() {
        assertTrue(Stopwatch().start(0).lap(10).reset().isReset)
    }

    @Test
    fun formats() {
        assertEquals("0:00.0", Stopwatch.format(0))
        assertEquals("1:23.4", Stopwatch.format(83_456))
        assertEquals("1:02:03.9", Stopwatch.format(3_723_999))
        assertEquals("1:23", Stopwatch.formatShort(83_456))
    }
}
