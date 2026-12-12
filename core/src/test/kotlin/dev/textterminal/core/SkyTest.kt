package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkyTest {
    private val newYork = Observer(40.7128, -74.0060)
    private val greenwich = Observer(51.4769, -0.0005)
    private val nyZone = ZoneId.of("America/New_York")

    private fun assertNear(expected: Instant, actual: Instant?, tolerance: Duration, what: String) {
        assertNotNull(actual, what)
        val off = Duration.between(expected, actual).abs()
        assertTrue(off <= tolerance, "$what: expected $expected, got $actual ($off off)")
    }

    private fun assertClose(expected: Double, actual: Double, tolerance: Double, what: String) =
        assertTrue(abs(expected - actual) <= tolerance, "$what: expected $expected, got $actual")

    // --- SGP4 -----------------------------------------------------------

    /** Vallado's verification case for satellite 00005 (tcppver.out), WGS-72. */
    private val vanguard = Tle.parse(
        """
        1 00005U 58002B   00179.78495062  .00000023  00000-0  28098-4 0  4753
        2 00005  34.2682 348.7242 1859667 331.7664  19.3264 10.82419157413667
        """.trimIndent(),
    )!!

    @Test
    fun sgp4MatchesValladoAtEpoch() {
        val s = Sgp4(vanguard).propagate(0.0)!!
        assertClose(7022.46529266, s.x, 1e-3, "x")
        assertClose(-1400.08296755, s.y, 1e-3, "y")
        assertClose(0.03995155, s.z, 1e-3, "z")
        assertClose(1.893841015, s.vx, 1e-6, "vx")
        assertClose(6.405893759, s.vy, 1e-6, "vy")
        assertClose(4.534807250, s.vz, 1e-6, "vz")
    }

    @Test
    fun sgp4MatchesValladoSixHoursOn() {
        val s = Sgp4(vanguard).propagate(360.0)!!
        assertClose(-7154.03120202, s.x, 1e-2, "x")
        assertClose(-3783.17682504, s.y, 1e-2, "y")
        assertClose(-3536.19412294, s.z, 1e-2, "z")
        assertClose(4.741887409, s.vx, 1e-5, "vx")
        assertClose(-4.151817765, s.vy, 1e-5, "vy")
        assertClose(-2.093935425, s.vz, 1e-5, "vz")
    }

    private val iss = Tle.parse(
        """
        ISS (ZARYA)
        1 25544U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2927
        2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563537
        """.trimIndent(),
    )!!

    @Test
    fun readsATwoLineElementSet() {
        assertEquals("ISS (ZARYA)", iss.name)
        assertEquals(25544, iss.catalogNumber)
        assertNear(Instant.parse("2008-09-20T12:25:40Z"), iss.epoch, Duration.ofSeconds(1), "epoch")
        assertClose(-0.11606e-4, iss.bstar, 1e-12, "bstar")
        assertClose(51.6416, Math.toDegrees(iss.inclination), 1e-9, "inclination")
        assertClose(0.0006703, iss.eccentricity, 1e-12, "eccentricity")
        assertClose(15.72125391, iss.meanMotion, 1e-8, "mean motion")
        assertNull(Tle.parse("not a tle"))
    }

    @Test
    fun issStaysInLowOrbit() {
        val sgp4 = Sgp4(iss)
        for (h in 0..48 step 6) {
            val s = sgp4.at(iss.epoch.plus(Duration.ofHours(h.toLong())))!!
            val (lat, _, height) = Topo.subpoint(s, iss.epoch.plus(Duration.ofHours(h.toLong())))
            assertTrue(height in 320.0..380.0, "height $height")
            assertTrue(abs(lat) <= 52.0, "lat $lat")
            assertClose(7.7, s.speed, 0.1, "speed")
        }
    }

    @Test
    fun passesRiseClimbAndSet() {
        val sgp4 = Sgp4(iss)
        val passes = PassPredictor.passes(sgp4, newYork, iss.epoch, Duration.ofDays(2))
        assertTrue(passes.size in 3..12, "found ${passes.size}")
        passes.forEach { p ->
            assertTrue(p.rise < p.peak && p.peak < p.set, "order $p")
            val minutes = Duration.between(p.rise, p.set).toMinutes()
            assertTrue(minutes in 2..12, "length $minutes")
            assertTrue(p.maxElevation in 10.0..90.0)
            assertClose(0.0, Topo.lookAngle(sgp4.at(p.rise)!!, p.rise, newYork).altitude, 0.2, "rise elevation")
            assertClose(p.maxElevation, Topo.lookAngle(sgp4.at(p.peak)!!, p.peak, newYork).altitude, 0.01, "peak")
        }
    }

    // --- Sun --------------------------------------------------------------

    @Test
    fun sunriseAndSunsetInNewYorkAtTheSolstice() {
        val day = SkyCalc.sunDay(newYork, LocalDate.of(2024, 12, 21), nyZone)
        // Published: sunrise 7:16 AM, sunset 4:32 PM EST.
        assertNear(Instant.parse("2024-12-21T12:16:30Z"), day.rise, Duration.ofMinutes(2), "rise")
        assertNear(Instant.parse("2024-12-21T21:32:30Z"), day.set, Duration.ofMinutes(2), "set")
        assertNear(Instant.parse("2024-12-21T16:54:00Z"), day.noon, Duration.ofMinutes(2), "noon")
        assertClose(25.8, day.noonAltitude, 0.3, "noon altitude")
        assertTrue(day.dawn!! < day.rise!! && day.set!! < day.dusk!!)
        // Shortest day: barely changes from yesterday.
        assertTrue(day.change.abs() < Duration.ofSeconds(10), "change ${day.change}")
        assertTrue(day.dayLength in Duration.ofMinutes(9 * 60 + 12)..Duration.ofMinutes(9 * 60 + 18))
    }

    @Test
    fun longestDayAtGreenwich() {
        val day = SkyCalc.sunDay(greenwich, LocalDate.of(2024, 6, 21), ZoneId.of("Europe/London"))
        // Published: 4:43 AM and 9:21 PM BST.
        assertNear(Instant.parse("2024-06-21T03:43:30Z"), day.rise, Duration.ofMinutes(2), "rise")
        assertNear(Instant.parse("2024-06-21T20:21:30Z"), day.set, Duration.ofMinutes(2), "set")
    }

    @Test
    fun midnightSunHasNoSunrise() {
        val day = SkyCalc.sunDay(Observer(78.22, 15.65), LocalDate.of(2024, 6, 21), ZoneOffset.UTC)
        assertNull(day.rise)
        assertNull(day.set)
        assertEquals(Duration.ofDays(1), day.dayLength)
    }

    // --- Moon -------------------------------------------------------------

    @Test
    fun nextMoonPhasesMatchTheAlmanac() {
        val phases = SkyCalc.nextPhases(Instant.parse("2024-12-02T00:00:00Z")).toMap()
        val hour = Duration.ofMinutes(75)
        assertNear(Instant.parse("2024-12-08T15:27:00Z"), phases[MoonPhase.FIRST], hour, "first quarter")
        assertNear(Instant.parse("2024-12-15T09:02:00Z"), phases[MoonPhase.FULL], hour, "full")
        assertNear(Instant.parse("2024-12-22T22:18:00Z"), phases[MoonPhase.LAST], hour, "last quarter")
        assertNear(Instant.parse("2024-12-30T22:27:00Z"), phases[MoonPhase.NEW], hour, "new")
    }

    @Test
    fun fullMoonIsFullyLit() {
        val m = SkyCalc.moon(newYork, Instant.parse("2024-12-15T09:02:00Z"))
        assertTrue(m.illumination > 0.99, "lit ${m.illumination}")
        assertEquals("full moon", m.name)
        val quarter = SkyCalc.moon(null, Instant.parse("2024-12-08T15:27:00Z"))
        assertEquals("first quarter", quarter.name)
        assertNull(quarter.nextRise)
    }

    @Test
    fun moonriseIsWhenTheMoonClearsTheHorizon() {
        val m = SkyCalc.moon(newYork, Instant.parse("2024-12-10T12:00:00Z"))
        val rise = assertNotNull(m.nextRise)
        assertClose(SkyCalc.RISE_ALTITUDE, Astro.moonPosition(rise, newYork).altitude, 0.05, "moonrise altitude")
        // The waxing gibbous Moon rose around 1:30 PM EST on Dec 10 2024 in New York.
        assertNear(Instant.parse("2024-12-10T18:30:00Z"), rise, Duration.ofMinutes(20), "moonrise")
    }

    // --- Commands and format -----------------------------------------------

    @Test
    fun skyCommandParses() {
        assertEquals(Command.Sky(null), CommandParser.parse("sky"))
        assertEquals(Command.Sky(SkySection.ISS), CommandParser.parse("sky iss"))
        assertEquals(Command.Sky(SkySection.CLOCK), CommandParser.parse("sky time"))
        assertTrue(CommandParser.parse("sky foo") is Command.Usage)
    }

    private val input = SkyInput(
        location = SkyLocation(newYork, 4.0, fromGps = true),
        tle = iss,
        clock = ClockReading(vsGpsMs = 84.0, fromGnssClock = true, gpsAgeSeconds = 1, vsNetworkMs = -1250.0),
    )

    @Test
    fun everyLineFitsTheScreen() {
        val now = iss.epoch.plus(Duration.ofHours(3))
        val report = SkyCalc.report(input, now, nyZone)
        val lines = SkyFormat.lines(input, report, now.atZone(nyZone))
        lines.forEach { assertTrue(it.text.length <= SkyFormat.WIDTH, "too wide: '${it.text}'") }
        val text = lines.joinToString("\n") { it.text }
        println(text)
        assertTrue("-- sun " in text && "-- moon " in text && "-- iss " in text && "-- clock " in text)
        assertTrue(" vs gps      84 ms  fast" in text, text)
        assertTrue(" vs net     1.25 s  slow" in text, text)
        assertTrue(" 40.71N 74.01W gps ±4m" in text)
        assertTrue(text.contains(" day  rise    len el path"))
    }

    @Test
    fun showsWhatIsMissing() {
        val now = Instant.parse("2024-12-10T12:00:00Z")
        val empty = SkyInput(locationProblem = "allow location", tleProblem = "iss: offline")
        val lines = SkyFormat.lines(empty, SkyCalc.report(empty, now, nyZone), now.atZone(nyZone))
        assertEquals(SkyLine(" allow location", SkyLine.Kind.PROBLEM), lines.first())
        assertTrue(lines.any { it.text == " iss: offline" })
        assertTrue(lines.any { it.text.startsWith(" waxing gibbous") }, "moon phase works without location")
    }

    /** The exact lines SkyScreenTest looks for on the emulator. */
    @Test
    fun linesTheUiTestUses() {
        val now = java.time.ZonedDateTime.of(2024, 12, 21, 12, 0, 0, 0, nyZone)
        val ui = input.copy(tle = null, tleProblem = "iss: offline", clock = input.clock.copy(vsNetworkMs = -1250.0))
        val text = SkyFormat.lines(ui, SkyCalc.report(ui, now.toInstant(), nyZone), now).map { it.text }
        assertTrue(" sunrise   7:16 AM  az 121" in text, text.joinToString("\n"))
        assertTrue(" utc      17:00:00" in text)
        assertTrue(" vs gps      84 ms  fast" in text)
        assertTrue(" iss: offline" in text)
    }

    @Test
    fun formatsOffsets() {
        assertEquals("84 ms", SkyFormat.offset(-84.2))
        assertEquals("1.25 s", SkyFormat.offset(1250.0))
        assertEquals("2m 05s", SkyFormat.offset(125_000.0))
        assertEquals("NE", compassPoint(44.0))
        assertEquals("N", compassPoint(350.0))
    }
}
