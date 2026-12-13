package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SkyPlanetsTest {
    private val newYork = Observer(40.7128, -74.0060)
    private val nyZone = ZoneId.of("America/New_York")

    private fun assertClose(expected: Double, actual: Double, tolerance: Double, what: String) =
        assertTrue(abs(expected - actual) <= tolerance, "$what: expected $expected, got $actual")

    private fun assertNear(expected: Instant, actual: Instant, tolerance: Duration, what: String) {
        val off = Duration.between(expected, actual).abs()
        assertTrue(off <= tolerance, "$what: expected $expected, got $actual ($off off)")
    }

    // --- ephemeris -----------------------------------------------------------

    /**
     * Apparent ecliptic longitude and latitude of date at 2026-12-13 17:00 UTC
     * from astropy's built-in ephemeris (ERFA, VSOP87-based).
     */
    @Test
    fun planetsAreWithinAFewArcminutes() {
        val t = Instant.parse("2026-12-13T17:00:00Z")
        val expected = mapOf(
            Body.SUN to (261.697 to 0.0),
            Body.MOON to (312.269 to -0.883),
            Body.MERCURY to (251.237 to 0.030),
            Body.VENUS to (216.794 to 2.729),
            Body.MARS to (156.127 to 2.677),
            Body.JUPITER to (147.017 to 0.854),
            Body.SATURN to (7.943 to -2.536),
            Body.URANUS to (62.945 to -0.145),
            Body.NEPTUNE to (1.614 to -1.390),
        )
        expected.forEach { (body, lonLat) ->
            val p = Ephemeris.position(body, t)
            assertClose(lonLat.first, p.lon, 0.05, "${body.label} longitude")
            assertClose(lonLat.second, p.lat, 0.05, "${body.label} latitude")
        }
    }

    @Test
    fun magnitudesAreSensible() {
        val t = Instant.parse("2026-12-13T17:00:00Z")
        val mag = Body.entries.associateWith { Ephemeris.position(it, t).magnitude }
        assertTrue(mag.getValue(Body.VENUS) < -3.5, "venus is the brightest planet")
        assertTrue(mag.getValue(Body.NEPTUNE) > 7, "neptune needs a telescope")
        assertTrue(mag.getValue(Body.MOON) in -13.0..-4.0)
    }

    // --- eclipses -----------------------------------------------------------------

    @Test
    fun findsTheKnownEclipses() {
        val found = Eclipses.between(Instant.parse("2024-01-01T00:00:00Z"), Instant.parse("2027-09-01T00:00:00Z"))
        // Greatest eclipse times from NASA's eclipse catalogues (Espenak), UTC.
        val known = listOf(
            Triple("2024-03-25T07:13:00Z", false, Eclipse.Type.PENUMBRAL),
            Triple("2024-04-08T18:17:00Z", true, Eclipse.Type.TOTAL),
            Triple("2024-09-18T02:44:00Z", false, Eclipse.Type.PARTIAL),
            Triple("2024-10-02T18:45:00Z", true, Eclipse.Type.ANNULAR),
            Triple("2025-03-14T06:59:00Z", false, Eclipse.Type.TOTAL),
            Triple("2025-03-29T10:47:00Z", true, Eclipse.Type.PARTIAL),
            Triple("2025-09-07T18:12:00Z", false, Eclipse.Type.TOTAL),
            Triple("2025-09-21T19:42:00Z", true, Eclipse.Type.PARTIAL),
            Triple("2026-02-17T12:12:00Z", true, Eclipse.Type.ANNULAR),
            Triple("2026-03-03T11:34:00Z", false, Eclipse.Type.TOTAL),
            Triple("2026-08-12T17:46:00Z", true, Eclipse.Type.TOTAL),
            Triple("2026-08-28T04:13:00Z", false, Eclipse.Type.PARTIAL),
            Triple("2027-02-06T16:00:00Z", true, Eclipse.Type.ANNULAR),
            Triple("2027-02-20T23:13:00Z", false, Eclipse.Type.PENUMBRAL),
            Triple("2027-08-02T10:07:00Z", true, Eclipse.Type.TOTAL),
            Triple("2027-08-17T07:14:00Z", false, Eclipse.Type.PENUMBRAL),
        )
        assertEquals(known.size, found.size, found.joinToString("\n"))
        known.zip(found).forEach { (k, e) ->
            assertNear(Instant.parse(k.first), e.max, Duration.ofMinutes(3), "eclipse ${k.first}")
            assertEquals(k.second, e.solar, k.first)
            assertEquals(k.third, e.type, k.first)
        }
    }

    @Test
    fun knowsWhereTheSolarEclipseIsTotal() {
        val april2024 = Eclipses.between(Instant.parse("2024-04-01T00:00:00Z"), Instant.parse("2024-04-30T00:00:00Z")).single()
        val dallas = Eclipses.local(april2024, Observer(32.78, -96.80))
        assertTrue(dallas.central, "Dallas was in the path of totality")
        assertNear(Instant.parse("2024-04-08T18:41:30Z"), dallas.best, Duration.ofMinutes(3), "totality in Dallas")
        val chicago = Eclipses.local(april2024, Observer(41.88, -87.63))
        assertFalse(chicago.central)
        assertClose(0.94, chicago.coverage, 0.03, "Chicago saw about 94%")
        val august2027 = Eclipses.between(Instant.parse("2027-08-01T00:00:00Z"), Instant.parse("2027-08-03T00:00:00Z")).single()
        assertFalse(Eclipses.local(august2027, newYork).seen, "night in New York")
    }

    @Test
    fun knowsIfALunarEclipseIsUp() {
        val march2025 = Eclipses.between(Instant.parse("2025-03-13T00:00:00Z"), Instant.parse("2025-03-15T00:00:00Z")).single()
        assertTrue(Eclipses.local(march2025, newYork).atMax, "seen across the Americas")
        assertFalse(Eclipses.local(march2025, Observer(28.61, 77.21)).seen, "daytime in Delhi")
    }

    // --- events -----------------------------------------------------------------

    private val now = Instant.parse("2026-12-13T22:00:00Z")
    private val events = SkyEvents.upcoming(newYork, now, nyZone)

    private fun event(title: String) = assertNotNull(events.firstOrNull { it.title.startsWith(title) }, "no $title in ${events.map { it.title }}")

    @Test
    fun listsShowersEclipsesAndSeasons() {
        val geminids = event("geminids")
        assertEquals(14, geminids.time.atZone(nyZone).dayOfMonth, "Geminids peak the night of Dec 13-14")
        assertTrue(geminids.detail!!.startsWith("150/h moon "))
        // The December solstice of 2026 is at 20:50 UTC on the 21st.
        assertNear(Instant.parse("2026-12-21T20:50:00Z"), event("winter solstice").time, Duration.ofMinutes(20), "solstice")
        assertEquals("annular, not seen here", events.first { it.title == "solar eclipse" }.detail)
        assertTrue(events.any { it.title == "lunar eclipse" && it.detail!!.startsWith("penumbral, seen") })
        assertTrue(events.zipWithNext().all { (a, b) -> a.time <= b.time }, "in date order")
    }

    @Test
    fun listsPairsAndPlanetsAtTheirBest() {
        // Jupiter is opposite the Sun on 2027 Feb 10-11.
        assertNear(Instant.parse("2027-02-11T00:00:00Z"), event("jupiter opposition").time, Duration.ofDays(1), "jupiter opposition")
        assertTrue(events.any { it.title.startsWith("moon-jupiter ") })
        events.forEach { e ->
            assertTrue(e.title.length <= 20, "title too long: ${e.title}")
            assertTrue((e.detail?.length ?: 0) <= 25, "detail too long: ${e.detail}")
        }
    }

    // --- format -----------------------------------------------------------------

    private val input = SkyInput(location = SkyLocation(newYork, 5.0, fromGps = true))

    @Test
    fun mapPutsPlanetsWhereTheyAre() {
        val at = ZonedDateTime.of(2026, 12, 13, 21, 0, 0, 0, nyZone)
        val report = SkyCalc.report(input, at.toInstant(), nyZone)
        val lines = SkyFormat.lines(input, report, at, setOf(SkySection.PLANETS))
        val text = lines.map { it.text }
        println(text.joinToString("\n"))
        lines.forEach { assertTrue(it.text.length <= SkyFormat.WIDTH, "too wide: '${it.text}'") }
        assertEquals("   +N--NE-E--SE-S--SW-W--NW-", text.first { it.startsWith("   +") })
        // Saturn, 41 degrees up in the south-west: the 30 band, column 225/15 = 15.
        val saturn = report.bodies.first { it.body == Body.SATURN }
        assertTrue(saturn.up)
        val row = text.first { it.startsWith(" 30|") }
        assertEquals('S', row[4 + 15], row)
        assertTrue(lines.first { it.text.startsWith(" 30|") }.marks.contains(4 + 15))
        assertTrue(text.any { it.startsWith(" S saturn  41° SW") }, text.joinToString("\n"))
        assertTrue(text.any { it.startsWith(" J jupiter rise ") })
    }

    @Test
    fun mapFacesNorthSouthOfTheEquator() {
        val lines = SkyFormat.planetMap(emptyList(), faceSouth = false)
        assertEquals("   +S--SW-W--NW-N--NE-E--SE-", lines.last().text)
    }

    @Test
    fun eventsSectionFitsAndMarksTheYear() {
        val at = now.atZone(nyZone)
        val lines = SkyFormat.lines(input, SkyCalc.report(input, now, nyZone), at, setOf(SkySection.EVENTS))
        lines.forEach { assertTrue(it.text.length <= SkyFormat.WIDTH, "too wide: '${it.text}'") }
        val text = lines.map { it.text }
        println(text.joinToString("\n"))
        assertEquals(" Dec 14 geminids", text[2])
        assertEquals(SkyLine.Kind.ACTIVE, lines[2].kind, "tonight")
        assertTrue(" 2027" in text)
    }

    @Test
    fun worksWithoutALocation() {
        val none = SkyInput()
        val lines = SkyFormat.lines(none, SkyCalc.report(none, now, nyZone), now.atZone(nyZone), setOf(SkySection.PLANETS, SkySection.EVENTS))
        val text = lines.map { it.text }
        assertTrue(" waiting for location" in text)
        assertTrue(text.any { it.endsWith("geminids") })
        assertTrue(text.any { it.endsWith("dec solstice 3PM") }, text.joinToString("\n"))
    }

    @Test
    fun skyCommandOpensTheNewTabs() {
        assertEquals(Command.Sky(SkySection.PLANETS), CommandParser.parse("sky planets"))
        assertEquals(Command.Sky(SkySection.PLANETS), CommandParser.parse("sky map"))
        assertEquals(Command.Sky(SkySection.EVENTS), CommandParser.parse("sky events"))
        assertEquals(Command.Sky(SkySection.EVENTS), CommandParser.parse("sky meteors"))
    }
}
