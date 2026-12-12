package dev.textterminal.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioScopeTest {
    private val rate = 48000
    private val analyser = AudioAnalyser(rate)

    private fun sine(hz: Double, amplitude: Double, n: Int = 4096) =
        ShortArray(n) { (amplitude * 32767 * sin(2 * PI * hz * it / rate)).roundToInt().toShort() }

    @Test
    fun fftFindsATone() {
        val n = 64
        val re = DoubleArray(n) { sin(2 * PI * 5 * it / n) }
        val im = DoubleArray(n)
        Fft.transform(re, im)
        val mags = DoubleArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
        assertEquals(5, mags.indices.maxBy { mags[it] })
    }

    @Test
    fun fullScaleSineReadsAboutMinus3dBfsAndItsFrequency() {
        val r = analyser.analyse(sine(1000.0, 1.0))
        assertEquals(-3.0, r.dbZ, 0.1)
        // A-weighting is 0 dB at 1 kHz.
        assertEquals(r.dbZ, r.dbA, 0.3)
        assertEquals(0.0, r.peakDb, 0.1)
        assertEquals(1000.0, assertNotNull(r.dominantHz), 3.0)
        val loudestBin = r.bins.max()
        assertEquals(0.0, loudestBin, 1.5)
    }

    @Test
    fun aWeightingCutsLowHum() {
        val r = analyser.analyse(sine(60.0, 0.5))
        assertEquals(-9.0, r.dbZ, 0.2)
        assertTrue(r.dbA < r.dbZ - 20, "60 Hz should be ~26 dB down in A, was ${r.dbZ - r.dbA}")
        assertEquals(-26.2, Weighting.aWeighting(63.0), 0.2)
        assertEquals(0.0, Weighting.aWeighting(1000.0), 0.05)
    }

    @Test
    fun silenceHasNoTone() {
        val r = analyser.analyse(ShortArray(4096))
        assertEquals(AudioAnalyser.SILENCE, r.dbZ)
        assertNull(r.dominantHz)
    }

    @Test
    fun notesAreNamed() {
        assertEquals("A4 +0c", Notes.name(440.0))
        assertEquals("C4 +0c", Notes.name(261.63))
        assertEquals("A4 +20c", Notes.name(445.1))
        assertEquals("A#4 -29c", Notes.name(458.4))
        assertEquals("E2 +0c", Notes.name(82.41))
    }

    @Test
    fun stateTracksMinMaxAverageAndCalibration() {
        val loud = analyser.analyse(sine(1000.0, 0.1)) // -23 dBFS
        val quiet = analyser.analyse(sine(1000.0, 0.01)) // -43 dBFS
        var s = ScopeState(calibration = 100)
        s = s.next(loud, 0).next(quiet, 100)
        assertEquals(77.0, s.max!!, 0.3)
        assertEquals(57.0, s.min!!, 0.3)
        // Leq of equal time at 77 and 57 dB is ~74 dB.
        assertEquals(74.0, s.average!!, 0.3)
        assertEquals(77.0, s.peakHold!!, 0.3)
        val c = s.calibrate(+5)
        assertEquals(82.0, c.max!!, 0.3)
        assertEquals(79.0, c.average!!, 0.3)
        assertEquals(ScopeState.MAX_CALIBRATION, s.calibrate(1000).calibration)
        val r = s.reset()
        assertNull(r.max)
        assertEquals(100, r.calibration)
    }

    @Test
    fun peakHoldExpiresAndHoldFreezes() {
        val loud = analyser.analyse(sine(1000.0, 0.1))
        val quiet = analyser.analyse(sine(1000.0, 0.01))
        var s = ScopeState(calibration = 100).next(loud, 0).next(quiet, 1000)
        assertEquals(77.0, s.peakHold!!, 0.3)
        s = s.next(quiet, 2000)
        assertEquals(57.0, s.peakHold!!, 0.3)
        val held = s.copy(held = true)
        assertEquals(held, held.next(loud, 3000))
    }

    @Test
    fun spectrumBarsRiseAtOnceAndFallSlowly() {
        val tone = analyser.analyse(sine(1000.0, 0.5))
        val silent = analyser.analyse(ShortArray(4096))
        val col = AudioFormat.columnOf(1000.0)
        var s = ScopeState().next(tone, 0)
        val top = s.columns[col]
        assertTrue(top > -10, "1 kHz column was $top")
        s = s.next(silent, 50)
        assertEquals(top - ScopeState.FALL_DB_PER_READING, s.columns[col], 0.01)
        assertEquals(top, s.columnPeaks[col], 0.01)
    }

    @Test
    fun everyLineFitsAndTheToneShows() {
        val noise = Random(1)
        val samples = sine(440.0, 0.3).map { (it + noise.nextInt(-200, 200)).toShort() }.toShortArray()
        var s = ScopeState()
        repeat(40) { s = s.next(analyser.analyse(samples), it * 100L) }
        val lines = AudioFormat.lines(s)
        lines.forEach { assertTrue(it.text.length <= AudioFormat.WIDTH, "too wide: '${it.text}'") }
        val text = lines.joinToString("\n") { it.text }
        println(text)
        assertTrue(lines.any { it.text.startsWith(" tone 440 Hz  A4") }, text)
        assertEquals(AudioFormat.ROWS, lines.count { it.kind == ScopeLine.Kind.BARS })
        val col = AudioFormat.columnOf(440.0)
        val topBar = lines.first { it.kind == ScopeLine.Kind.BARS }
        assertEquals('#', topBar.text[4 + col])
        assertTrue(lines.none { it.kind == ScopeLine.Kind.PROBLEM })
    }

    @Test
    fun emptyAndProblemStatesFit() {
        val lines = AudioFormat.lines(ScopeState(problem = "tap to allow mic access", held = true))
        lines.forEach { assertTrue(it.text.length <= AudioFormat.WIDTH, "too wide: '${it.text}'") }
        assertEquals("tap to allow mic access", lines.first().text)
        assertTrue(lines.any { it.text == " -- dBA" })
        println(lines.joinToString("\n") { it.text })
    }

    @Test
    fun scalesAndMeter() {
        assertEquals("[##########.|.............]", AudioFormat.meter(60.0, 68.0))
        assertEquals("[#########################]", AudioFormat.meter(130.0, 130.0))
        assertEquals("[.........................]", AudioFormat.meter(null, null))
        assertEquals("20   40   60   80   100  120", AudioFormat.meterScale())
        assertEquals("    50 100      1k 2k    10k", AudioFormat.frequencyScale())
        assertTrue(AudioFormat.frequencyScale().length <= AudioFormat.WIDTH)
        assertTrue(AudioFormat.meterScale().length <= AudioFormat.WIDTH)
        assertEquals("440 Hz", AudioFormat.hz(440.4))
        assertEquals("2.5 kHz", AudioFormat.hz(2460.0))
        assertEquals("12 kHz", AudioFormat.hz(12300.0))
        assertTrue(abs(AudioFormat.columnLowHz(AudioFormat.COLUMNS) - AudioFormat.HIGH_HZ) < 0.01)
    }
}
