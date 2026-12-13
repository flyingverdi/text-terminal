package dev.textterminal.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RadarTest {
    /** Heathrow, roughly. */
    private val home = RadarPlace(51.4700, -0.4543)

    /** A trimmed adsb.lol / airplanes.live answer in readsb's format. */
    private val feed = """
        {"ac":[
          {"hex":"4ca7b5","type":"adsb_icao","flight":"RYR12AB ","r":"EI-DCL","t":"B738","desc":"BOEING 737-800",
           "alt_baro":35000,"alt_geom":35500,"gs":451.3,"track":90.2,"baro_rate":0,"squawk":"2341",
           "emergency":"none","category":"A3","lat":51.5700,"lon":-0.4543,"seen_pos":0.4,"seen":0.1},
          {"hex":"400f01","flight":"BAW9   ","r":"G-STBA","t":"B77W","alt_baro":"ground","gs":12.0,"track":270,
           "lat":51.4710,"lon":-0.4600,"seen_pos":1.0},
          {"hex":"~2a1b3c","alt_baro":4200,"gs":180,"track":180,"baro_rate":-1100,"squawk":"7700",
           "lat":51.40,"lon":-0.30,"seen_pos":2.0},
          {"hex":"abc123","flight":"OLD1","alt_baro":10000,"lat":51.5,"lon":-0.4,"seen_pos":90.0},
          {"hex":"def456","flight":"NOPOS","alt_baro":10000},
          {"hex":"aa0001","flight":"LASTPOS","alt_baro":12000,"lastPosition":{"lat":51.48,"lon":-0.40,"seen_pos":20.0}}
        ],"msg":"No error","now":1765500000000,"total":6,"ctime":1765500000000,"ptime":3}
    """.trimIndent()

    @Test
    fun parsesTheFeed() {
        val list = AdsbFeed.parse(feed)
        assertEquals(listOf("4ca7b5", "400f01", "2a1b3c", "aa0001"), list.map { it.hex }, "stale and positionless dropped")
        val ryr = list[0]
        assertEquals("RYR12AB", ryr.callsign)
        assertEquals("EI-DCL", ryr.registration)
        assertEquals("B738", ryr.type)
        assertEquals(35000, ryr.altFt)
        assertEquals(451.3, ryr.speedKt)
        assertNull(ryr.alert)
        val baw = list[1]
        assertTrue(baw.onGround)
        assertNull(baw.altFt)
        val sq = list[2]
        assertEquals("2A1B3C", sq.name, "no callsign or reg: the hex")
        assertEquals("emergency (7700)", sq.alert)
        assertEquals(-1100, sq.vertRateFpm)
        assertEquals(20.0, list[3].seenPosSec)
    }

    @Test
    fun emptyAndBrokenAnswers() {
        assertEquals(emptyList(), AdsbFeed.parse("""{"ac":[],"msg":"No error","now":1,"total":0}"""))
        assertEquals(emptyList(), AdsbFeed.parse("""{"msg":"No error","now":1,"total":0}"""))
        assertFailsWith<IllegalArgumentException> { AdsbFeed.parse("<html>rate limited</html>") }
        assertFailsWith<IllegalArgumentException> { AdsbFeed.parse("""{"error":"nope"}""") }
    }

    @Test
    fun url() {
        val u = AdsbFeed.url(AdsbFeed.SOURCES[0], 51.47, -0.4543, 25)
        assertEquals("https://api.adsb.lol/v2/point/51.4700/-0.4543/25", u)
        assertTrue(AdsbFeed.url(AdsbFeed.SOURCES[1], 0.0, 0.0, 9999).endsWith("/250"))
    }

    @Test
    fun geometry() {
        // 0.1 degree of latitude is 6 nm.
        assertTrue(abs(Geo.distanceNm(51.47, -0.45, 51.57, -0.45) - 6.0) < 0.05)
        assertTrue(abs(Geo.bearing(51.47, -0.45, 51.57, -0.45)) < 0.01)
        assertTrue(abs(Geo.bearing(0.0, 0.0, 0.0, 1.0) - 90) < 0.01)
        val (lat, lon) = Geo.destination(51.47, -0.45, 90.0, 10.0)
        assertTrue(abs(lat - 51.47) < 0.01 && lon > -0.45)
        assertTrue(abs(Geo.distanceNm(51.47, -0.45, lat, lon) - 10.0) < 0.01)
        assertEquals("N", Geo.compass(359.0))
        assertEquals("NE", Geo.compass(40.0))
        assertEquals("W", Geo.compass(268.0))
    }

    @Test
    fun aircraftMoveOnBetweenUpdates() {
        val a = Aircraft("x", 51.47, -0.45, speedKt = 360.0, track = 0.0)
        // 360 kt for 10 s is 1 nm north.
        val moved = a.movedOn(10.0)
        assertTrue(abs(Geo.distanceNm(a.lat, a.lon, moved.lat, moved.lon) - 1.0) < 0.01)
        assertTrue(moved.lat > a.lat)
        // Capped, and nothing guessed for parked aircraft.
        val far = a.movedOn(600.0)
        assertTrue(abs(Geo.distanceNm(a.lat, a.lon, far.lat, far.lon) - 3.0) < 0.01)
        assertEquals(a.copy(onGround = true), a.copy(onGround = true).movedOn(10.0))
    }

    @Test
    fun contactsAreNearestFirstAndLabelled() {
        val cs = RadarFormat.contacts(home, AdsbFeed.parse(feed), 25)
        assertEquals(listOf("BAW9", "LASTPOS", "RYR12AB", "2A1B3C"), cs.map { it.aircraft.name })
        assertEquals(listOf('1', '2', '3', '4'), cs.map { it.label })
        assertEquals(2, RadarFormat.contacts(home, AdsbFeed.parse(feed), 5).size)
    }

    @Test
    fun manyContactsRunOutOfLabels() {
        val many = (0 until 40).map { Aircraft("h$it", home.latitude + it * 0.001, home.longitude) }
        val cs = RadarFormat.contacts(home, many, 25)
        assertEquals('z', cs[34].label)
        assertNull(cs[35].label)
        val text = RadarFormat.lines(RadarInput(home, aircraft = many, fetchedAtMs = 0), 25, 0).map { it.text }
        assertTrue(" +5 more further out" in text)
    }

    @Test
    fun cells() {
        assertEquals("gnd", RadarFormat.altText(Aircraft("a", 0.0, 0.0, onGround = true)))
        assertEquals("850", RadarFormat.altText(Aircraft("a", 0.0, 0.0, altFt = 850)))
        assertEquals("8.2k", RadarFormat.altText(Aircraft("a", 0.0, 0.0, altFt = 8240)))
        assertEquals("35k", RadarFormat.altText(Aircraft("a", 0.0, 0.0, altFt = 35000)))
        assertEquals("--", RadarFormat.altText(Aircraft("a", 0.0, 0.0)))
        assertEquals("^", RadarFormat.climbText(Aircraft("a", 0.0, 0.0, vertRateFpm = 1500)))
        assertEquals("v", RadarFormat.climbText(Aircraft("a", 0.0, 0.0, vertRateFpm = -800)))
        assertEquals(" ", RadarFormat.climbText(Aircraft("a", 0.0, 0.0, vertRateFpm = 64)))
        assertEquals(25, RadarFormat.RANGES[2])
        assertEquals(50, RadarFormat.nextRange(25))
        assertEquals(5, RadarFormat.nextRange(250))
        assertEquals(10, RadarFormat.nextRange(7))
    }

    private val input = RadarInput(home, aircraft = AdsbFeed.parse(feed), fetchedAtMs = 1_000, source = "adsb.lol")

    @Test
    fun everyLineFitsTheScreen() {
        val all = AdsbFeed.parse(feed).map { it.hex }.toSet()
        val lines = RadarFormat.lines(input, 25, 4_000, expanded = all)
        lines.forEach { assertTrue(it.text.length <= RadarFormat.WIDTH, "too wide: '${it.text}'") }
        val text = lines.joinToString("\n") { it.text }
        println(text)
        assertTrue(" 4 aircraft within 25nm" in text, text)
        assertTrue(" upd 3s ago via adsb.lol" in text, text)
        assertTrue(" ! 2A1B3C emergency (7700)" in text, text)
        assertTrue("-- map 25nm " in text && "-- aircraft " in text)
        assertTrue(" + you  rings 12.5/25nm" in text, text)
        assertTrue(RadarFormat.COLUMNS in text)
        assertTrue("  B738  reg EI-DCL  trk 090" in text, "expanded details")
    }

    @Test
    fun rowsLineUpWithTheColumns() {
        val c = RadarFormat.contacts(home, AdsbFeed.parse(feed), 25).first { it.aircraft.callsign == "RYR12AB" }
        val row = RadarFormat.row(c)
        assertEquals("3 RYR12AB   35k  451  6.0 N", row)
        val cols = RadarFormat.COLUMNS
        assertEquals(cols.indexOf("alt") + 2, row.indexOf("35k") + 2, "alt right-aligned")
        assertEquals(cols.indexOf("kt") + 1, row.indexOf("451") + 2)
        assertEquals(cols.indexOf("nm") + 1, row.indexOf("6.0") + 2)
    }

    @Test
    fun mapPutsAircraftWhereTheyAre() {
        val cs = RadarFormat.contacts(home, AdsbFeed.parse(feed), 25)
        val map = RadarFormat.map(cs, 25)
        assertEquals(RadarFormat.MAP_RY * 2 + 1, map.size)
        map.forEach { assertTrue(it.text.length <= RadarFormat.WIDTH, "too wide: '${it.text}'") }
        val rows = map.map { it.text }
        assertEquals('N', rows[0][1 + RadarFormat.MAP_RX])
        // RYR12AB is 6 nm due north: a quarter of the range above the middle.
        val ryrRow = RadarFormat.MAP_RY - Math.round(6.0 / 25 * RadarFormat.MAP_RY).toInt()
        assertEquals('3', rows[ryrRow][1 + RadarFormat.MAP_RX], rows.joinToString("\n"))
        // BAW9 is a few hundred metres away: it sits on the phone's spot.
        assertEquals('1', rows[RadarFormat.MAP_RY][1 + RadarFormat.MAP_RX])
        val ryrSpan = map[ryrRow].spans.single { it.start == 1 + RadarFormat.MAP_RX }
        assertEquals(Tint.CYAN, ryrSpan.tint, "high aircraft are cyan")
    }

    @Test
    fun showsWhatIsMissing() {
        assertEquals(
            RadarLine(" allow location (tap)", RadarLine.Kind.PROBLEM),
            RadarFormat.lines(RadarInput(placeProblem = "allow location (tap)"), 25, 0).single(),
        )
        val waiting = RadarFormat.lines(RadarInput(home), 25, 0).map { it.text }
        assertEquals(" asking the feed...", waiting.first())
        val offline = RadarFormat.lines(RadarInput(home, feedProblem = "feed: offline"), 25, 0).map { it.text }
        assertEquals(" feed: offline", offline.first())
        val stale = RadarFormat.lines(input.copy(feedProblem = "feed: offline"), 25, 61_000).map { it.text }
        assertTrue(" feed: offline, upd 1m" in stale, stale.joinToString("\n"))
        val none = RadarFormat.lines(RadarInput(home, fetchedAtMs = 0), 25, 0, setOf(RadarView.LIST)).map { it.text }
        assertTrue(" no aircraft in range" in none)
    }

    @Test
    fun oneViewAtATime() {
        val map = RadarFormat.lines(input, 25, 1_000, setOf(RadarView.MAP)).map { it.text }
        assertTrue(map.none { it.startsWith("-- aircraft") })
        val list = RadarFormat.lines(input, 25, 1_000, setOf(RadarView.LIST)).map { it.text }
        assertTrue(list.none { it.startsWith("-- map") })
    }

    @Test
    fun radarCommandParses() {
        assertEquals(Command.Radar(null, null), CommandParser.parse("radar"))
        assertEquals(Command.Radar(RadarView.MAP, null), CommandParser.parse("radar map"))
        assertEquals(Command.Radar(RadarView.LIST, 50), CommandParser.parse("radar list 50"))
        assertEquals(Command.Radar(RadarView.LIST, 10), CommandParser.parse("radar 10nm ls"))
        assertEquals(Command.Radar(null, 100), CommandParser.parse("Radar 100"))
        assertTrue(CommandParser.parse("radar 0") is Command.Usage)
        assertTrue(CommandParser.parse("radar 900") is Command.Usage)
        assertTrue(CommandParser.parse("radar foo") is Command.Usage)
        assertTrue(CommandParser.parse("radar map list") is Command.Usage)
        CommandRunner.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
        assertTrue(CommandRunner.HELP.any { it.startsWith("radar") })
    }

    /** The exact lines RadarScreenTest looks for on the emulator. */
    @Test
    fun linesTheUiTestUses() {
        val ui = RadarInput(
            RadarPlace(51.47, -0.4543),
            aircraft = listOf(
                Aircraft(
                    "4ca7b5", 51.57, -0.4543, callsign = "RYR12AB", registration = "EI-DCL", type = "B738",
                    description = "BOEING 737-800", altFt = 35000, speedKt = 451.0, squawk = "2341",
                ),
            ),
            fetchedAtMs = 0,
            source = "adsb.lol",
        )
        val text = RadarFormat.lines(ui, 25, 3_000).map { it.text }
        assertTrue(" 1 aircraft within 25nm" in text, text.joinToString("\n"))
        assertTrue(" upd 3s ago via adsb.lol" in text)
        assertTrue("1 RYR12AB   35k  451  6.0 N" in text)
        assertTrue(" + you  rings 12.5/25nm" in text)
        val open = RadarFormat.lines(ui, 25, 0, setOf(RadarView.LIST), setOf("4ca7b5")).map { it.text }
        assertTrue("  B738  reg EI-DCL" in open)
        assertTrue("  Ryanair  Boeing 737-800" in open)
    }

    @Test
    fun airlineAndAircraftNames() {
        assertEquals("United", AircraftNames.airline("UAL1234"))
        assertEquals("Southwest", AircraftNames.airline("swa42"))
        assertEquals("British Airways", AircraftNames.airline("BAW9"))
        assertNull(AircraftNames.airline("N123AB"), "private: a registration")
        assertNull(AircraftNames.airline("UALX"))
        assertNull(AircraftNames.airline("ZZZ123"))
        assertEquals("Boeing 737 MAX 8", AircraftNames.aircraftText("B38M", null, 26))
        assertEquals("737 MAX 8", AircraftNames.aircraftText("B38M", null, 12), "maker dropped when short of room")
        assertEquals("Odd Plane X1", AircraftNames.aircraftText("ZZZZ", "ODD PLANE X1", 26), "feed's description")
        assertEquals("ZZZZ", AircraftNames.aircraftText("ZZZZ", null, 26))
        assertNull(AircraftNames.aircraftText(null, null, 26))
    }

    @Test
    fun subRowsNameTheAirlineAndAircraft() {
        val cs = RadarFormat.contacts(home, AdsbFeed.parse(feed), 25).associateBy { it.aircraft.hex }
        assertEquals("  Ryanair  Boeing 737-800", RadarFormat.subRow(cs.getValue("4ca7b5")))
        assertEquals("  British Airways  777-300ER", RadarFormat.subRow(cs.getValue("400f01")), "maker dropped to fit")
        assertEquals("", RadarFormat.subRow(cs.getValue("2a1b3c")), "nothing known")
        val private = RadarFormat.contacts(home, listOf(Aircraft("a1", 51.48, -0.45, callsign = "N512SR", registration = "N512SR", type = "SR22")), 25)
        assertEquals("  Cirrus SR22", RadarFormat.subRow(private.single()))
        val charter = RadarFormat.contacts(home, listOf(Aircraft("a2", 51.48, -0.45, callsign = "XYZ1", registration = "N1", type = "C172")), 25)
        assertEquals("  Cessna 172  N1", RadarFormat.subRow(charter.single()))
        val all = RadarFormat.contacts(home, AdsbFeed.parse(feed), 25).map { RadarFormat.subRow(it) }
        all.forEach { assertTrue(it.length <= RadarFormat.WIDTH, "too wide: '$it'") }
    }

    @Test
    fun compassRibbonCentresOnTheHeading() {
        val north = RadarFormat.ribbon(Facing(0.0))
        north.forEach { println(it.text); assertTrue(it.text.length <= RadarFormat.WIDTH, "too wide: '${it.text}'") }
        val mid = 1 + RadarFormat.MAP_RX
        assertEquals('N', north[0].text[mid])
        assertEquals('^', north[1].text[mid])
        assertTrue(north[1].text.endsWith("^ 000 N"), north[1].text)
        assertEquals(Tint.RED, north[0].spans.single { it.start == mid }.tint)
        // NE is 45 degrees right: 9 columns at 5 degrees each.
        assertEquals("NE", north[0].text.substring(mid + 9, mid + 11))
        assertEquals("NW", north[0].text.substring(mid - 9, mid - 7))

        val ne = RadarFormat.ribbon(Facing(30.0))
        assertEquals('N', ne[0].text[mid - 6], ne[0].text)
        assertTrue(ne[1].text.endsWith("^ 030 NE"))

        // Facing south-east, north is behind on the left: turn left.
        val se = RadarFormat.ribbon(Facing(135.0))
        assertTrue(se[0].text.startsWith(" <N"), se[0].text)
        assertEquals("SE", se[0].text.substring(mid, mid + 2))
        // Facing west, turn right.
        val w = RadarFormat.ribbon(Facing(260.0))
        assertTrue(w[0].text.endsWith("N>"), w[0].text)
        w.forEach { assertTrue(it.text.length <= RadarFormat.WIDTH) }

        assertEquals(" compass unsure: wave in 8s", RadarFormat.ribbon(Facing(10.0, unsure = true)).last().text)
    }

    @Test
    fun mapMarksWhereThePhonePoints() {
        val map = RadarFormat.map(emptyList(), 25, facing = 90.0).map { it.text }
        assertEquals('*', map[RadarFormat.MAP_RY][1 + 2 * RadarFormat.MAP_RX], map.joinToString("\n"))
        val text = RadarFormat.lines(input, 25, 1_000, facing = Facing(90.0)).map { it.text }
        assertTrue(text.any { it.endsWith("^ 090 E") })
        assertTrue(" gnd <10k <25k 25k+ *face" in text, text.joinToString("\n"))
        text.forEach { assertTrue(it.length <= RadarFormat.WIDTH, "too wide: '$it'") }
        val none = RadarFormat.lines(input, 25, 1_000).map { it.text }
        assertTrue(none.none { it.contains('^') && it.contains(" 0") && it.trim().startsWith("^") })
    }
}
