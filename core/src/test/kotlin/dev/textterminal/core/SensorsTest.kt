package dev.textterminal.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensorsTest {
    private val g = 9.81

    private fun state(kind: SensorKind, vararg readings: List<Double>, name: String? = null, maxRange: Double? = null): SensorState =
        readings.fold(SensorState(kind, name = name, maxRange = maxRange)) { s, r -> s.withReading(r) }

    private val full = SensorSnapshot(
        listOf(
            state(SensorKind.ACCEL, listOf(0.1, 0.2, g), listOf(0.0, 0.1, g), name = "BMI260 Accelerometer"),
            state(SensorKind.GYRO, listOf(0.0, 0.01, -0.02), listOf(0.5, 0.0, 0.0)),
            state(SensorKind.MAG, listOf(0.0, 20.0, -40.0)),
            state(SensorKind.PRESSURE, listOf(1013.0), listOf(1012.6)),
            state(SensorKind.LIGHT, listOf(320.0)),
            state(SensorKind.PROXIMITY, listOf(5.0), maxRange = 5.0),
        ).associateBy { it.kind },
    )

    @Test
    fun everyLineFitsTheScreen() {
        val lines = SensorFormat.lines(full)
        lines.forEach { assertTrue(it.text.length <= SensorFormat.WIDTH, "too wide: '${it.text}'") }
        lines.forEach { l -> l.spans.forEach { assertTrue(it.start >= 0 && it.end <= l.text.length && it.start < it.end, "bad span in '${l.text}'") } }
        listOf("level", "accel", "gyro", "compass", "mag", "baro", "light", "prox").forEach { t ->
            assertTrue(lines.any { it.kind == SensorLine.Kind.HEADER && it.text.startsWith("-- $t ") }, "no $t header")
        }
    }

    @Test
    fun sectionsAreNamedLikeTheCommand() {
        assertEquals(SensorSection.LEVEL, SensorSection.named("bubble"))
        assertEquals(SensorSection.MOTION, SensorSection.named("Gyro"))
        assertEquals(SensorSection.ENV, SensorSection.named("prox"))
        assertNull(SensorSection.named("gps"))
        val onlyEnv = SensorFormat.lines(full, setOf(SensorSection.ENV))
        assertTrue(onlyEnv.first().text.startsWith("-- baro"))
        assertFalse(onlyEnv.any { it.text.startsWith("-- accel") })
    }

    @Test
    fun missingAndWaitingSensorsSaySo() {
        val lines = SensorFormat.lines(SensorSnapshot(mapOf(SensorKind.PRESSURE to SensorState(SensorKind.PRESSURE, available = false))), setOf(SensorSection.ENV))
        assertEquals(listOf("-- baro hPa", "  not on this phone"), lines.take(2).map { it.text.trimEnd('-').trimEnd() })
        assertTrue(lines.any { it.text == "  waiting..." })
    }

    @Test
    fun historyKeepsTheLastSparklineWorth() {
        var s = SensorState(SensorKind.LIGHT)
        repeat(40) { s = s.withReading(listOf(it.toDouble())) }
        assertEquals(SensorFormat.SPARK_WIDTH, s.history.size)
        assertEquals(39.0, s.history.last()[0])
        s = s.withReading(listOf(99.0), record = false)
        assertEquals(99.0, s.values[0])
        assertEquals(39.0, s.history.last()[0])
    }

    @Test
    fun gyroIsShownInDegrees() {
        val s = SensorState(SensorKind.GYRO).withReading(listOf(Math.PI, 0.0, 0.0))
        assertEquals(180.0, s.values[0], 1e-9)
    }

    @Test
    fun sparklineRisesAndStaysFlatWhenStill() {
        assertEquals("_.:-=+*#", SensorFormat.sparkline((0..7).map { it.toDouble() }, 0.0))
        // Noise far smaller than the minimum span draws a flat middle line.
        val still = SensorFormat.sparkline(listOf(9.80, 9.81, 9.79, 9.80), 1.0)
        assertEquals(1, still.toSet().size)
        assertEquals("", SensorFormat.sparkline(emptyList(), 1.0))
    }

    @Test
    fun signedNumbersKeepTheirWidth() {
        assertEquals("  +0.12", SensorFormat.signed(0.123))
        assertEquals("  +0.00", SensorFormat.signed(-0.0001))
        assertEquals("-123.46", SensorFormat.signed(-123.456))
        assertEquals("+1234.6", SensorFormat.signed(1234.56))
        assertEquals(" +12346", SensorFormat.signed(12345.6))
        assertEquals(7, SensorFormat.signed(1e9).length)
    }

    @Test
    fun tiltFollowsTheRaisedEdge() {
        val flat = SensorFormat.tilt(listOf(0.0, 0.0, g))
        assertTrue(flat.flat && flat.level)
        // Right edge raised: +x points a little up, so gravity reads positive on x.
        val right = SensorFormat.tilt(listOf(g * 0.1, 0.0, g))
        assertTrue(right.flat && right.x > 5 && abs(right.y) < 1e-9 && !right.level)
        val upright = SensorFormat.tilt(listOf(-g * 0.05, g, 0.1))
        assertFalse(upright.flat)
        assertTrue(upright.x < -2 && upright.x > -4)
        val sideways = SensorFormat.tilt(listOf(g, 0.0, 0.0))
        assertTrue(abs(sideways.x) < 1e-9 && sideways.level)
    }

    @Test
    fun bubbleSitsInTheMiddleWhenLevelAndFloatsUp() {
        val level = SensorFormat.bubble(Tilt(true, 0.0, 0.0))
        assertEquals(SensorFormat.RING_RY * 2 + 1, level.size)
        val mid = level[SensorFormat.RING_RY]
        assertTrue(mid.text.contains('O') && !mid.text.contains('+'))
        assertEquals(SensorTint.GREEN, mid.spans.single().tint)
        // Top raised: the bubble moves to the top half and goes yellow.
        val up = SensorFormat.bubble(Tilt(true, 0.0, 6.0))
        val row = up.indexOfFirst { it.text.contains('O') }
        assertTrue(row < SensorFormat.RING_RY)
        assertTrue(up[SensorFormat.RING_RY].text.contains('+'))
        assertEquals(SensorTint.YELLOW, up[row].spans.single().tint)
        // Far past full scale it stays on the ring.
        assertTrue(SensorFormat.bubble(Tilt(true, 80.0, 0.0))[SensorFormat.RING_RY].text.trimEnd().endsWith("O"))
    }

    @Test
    fun tubeMovesTheBubbleSideways() {
        val centred = SensorFormat.tube(Tilt(false, 0.0, 0.0)).text
        assertTrue(centred.contains("-O-"))
        val left = SensorFormat.tube(Tilt(false, -5.0, 0.0)).text
        assertTrue(left.indexOf('O') < left.indexOf('|'))
        assertTrue(SensorFormat.tube(Tilt(false, 45.0, 0.0)).text.endsWith("O]"))
    }

    @Test
    fun levelScreenSwitchesBetweenBubbleAndTube() {
        val flat = SensorFormat.level(state(SensorKind.ACCEL, listOf(0.0, 0.0, g)))
        assertTrue(flat.first().text.startsWith("-- level flat"))
        assertTrue(flat.any { it.text.endsWith("LEVEL") })
        val upright = SensorFormat.level(state(SensorKind.ACCEL, listOf(1.0, g, 0.0)))
        assertTrue(upright.first().text.startsWith("-- level upright"))
        assertTrue(upright.any { it.text.contains('[') })
        assertFalse(upright.any { it.text.endsWith("LEVEL") })
    }

    @Test
    fun headingMatchesTheCompass() {
        val down = listOf(0.0, 0.0, g)
        // Northern hemisphere field: north along the phone's top, dipping down into the ground.
        assertEquals(0.0, SensorFormat.heading(down, listOf(0.0, 20.0, -40.0))!!, 0.5)
        assertEquals(90.0, SensorFormat.heading(down, listOf(-20.0, 0.0, -40.0))!!, 0.5)
        assertEquals(180.0, SensorFormat.heading(down, listOf(0.0, -20.0, -40.0))!!, 0.5)
        assertEquals(270.0, SensorFormat.heading(down, listOf(20.0, 0.0, -40.0))!!, 0.5)
        assertNull(SensorFormat.heading(down, listOf(0.0, 0.0, -40.0)))
        assertEquals("NE", SensorFormat.point(40.0))
        assertEquals("N", SensorFormat.point(355.0))
    }

    @Test
    fun tapeIsCentredOnTheHeading() {
        val north = SensorFormat.tape(0.0)
        assertEquals(SensorFormat.WIDTH, north.length)
        assertEquals('N', north[SensorFormat.WIDTH / 2])
        val east = SensorFormat.tape(90.0)
        assertEquals('E', east[SensorFormat.WIDTH / 2])
        assertFalse(east.contains('N'))
        assertTrue(east.indexOf('+') in 0 until SensorFormat.WIDTH / 2)
        val compass = SensorFormat.compass(full[SensorKind.MAG], full[SensorKind.ACCEL])
        assertTrue(compass.first().text.startsWith("-- compass 0° N") || compass.first().text.startsWith("-- compass 1° N"))
    }

    @Test
    fun strongFieldWarnsOfAMagnet() {
        val near = SensorFormat.compass(state(SensorKind.MAG, listOf(300.0, 0.0, 0.0)), null)
        assertTrue(near.any { it.text == "  magnet nearby?" })
        assertFalse(SensorFormat.compass(full[SensorKind.MAG], null).any { it.kind == SensorLine.Kind.PROBLEM })
    }

    @Test
    fun environmentReadings() {
        assertEquals(0.0, SensorFormat.altitude(1013.25), 0.01)
        assertEquals(111.0, SensorFormat.altitude(1000.0), 2.0)
        val env = SensorFormat.lines(full, setOf(SensorSection.ENV)).map { it.text }
        assertTrue(env.any { it.startsWith("   1012.6 hPa ") })
        assertTrue(env.contains("  change -0.40 hPa"))
        assertTrue(env.contains("  indoor"))
        assertTrue(env.contains("  far  5.0 cm"))
        assertTrue(SensorFormat.near(0.0, 5.0))
        assertFalse(SensorFormat.near(5.0, 5.0))
        assertEquals("dark", SensorFormat.lightWord(2.0))
        assertEquals("sunlight", SensorFormat.lightWord(50_000.0))
    }
}
