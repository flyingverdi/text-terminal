package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SymaTest {
    /** Reads the 32 bits back out of a frame, most significant first. */
    private fun bits(s: IrSignal): Long {
        var v = 0L
        for (i in 0 until 32) v = (v shl 1) or if (s.pattern[3 + 2 * i] == SymaFrame.ONE_US) 1L else 0L
        return v
    }

    @Test
    fun frameIsHeaderThirtyTwoBitsAndAMark() {
        val s = SymaFrame(throttle = 100, yaw = 10, pitch = 120, trim = 63).signal()
        assertEquals(38_000, s.frequencyHz)
        assertEquals(listOf(2000, 2000), s.pattern.take(2))
        assertEquals(2 + 32 * 2 + 1, s.pattern.size)
        assertEquals(300, s.pattern.last())
        assertEquals(0x0A78643FL, bits(s))
        // Each frame fits well inside the gap before the next one.
        assertTrue(s.durationUs < SymaFrame.PERIOD_MS * 1000)
    }

    @Test
    fun channelBIsTheThrottleTopBit() {
        assertEquals(0x3F3F803FL, bits(SymaFrame(channel = SymaChannel.B).signal()))
        assertEquals(0x3F3F003FL, bits(SymaFrame().signal()))
    }

    @Test
    fun valuesAreClampedSoTheChannelBitIsNeverHit() {
        assertEquals(0x7F007F3FL, bits(SymaFrame(throttle = 500, yaw = 200, pitch = -5).signal()))
    }

    @Test
    fun readoutFitsTheScreen() {
        val lines = SymaFrame(throttle = 127).describe()
        assertEquals(listOf("thr 127 yaw  63", "pit  63 trm  63"), lines)
        lines.forEach { assertTrue(it.length <= 22) }
    }

    @Test
    fun irHeliOpensTheController() {
        assertEquals(Command.Ir(IrAction.Heli(SymaChannel.A)), CommandParser.parse("ir heli"))
        assertEquals(Command.Ir(IrAction.Heli(SymaChannel.B)), CommandParser.parse("ir syma b"))
        assertEquals(Command.Usage("usage: ir heli [a|b]"), CommandParser.parse("ir heli c"))
        assertEquals(Command.Usage("ir: 'heli' is a command"), CommandParser.parse("ir add heli up nec 1 2"))
    }
}
