package dev.textterminal.core

import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class AtcActions(var available: Boolean = true) : LauncherActions {
    val opened = mutableListOf<Pair<String?, AtcTab?>>()
    override fun launch(app: AppEntry) = Unit
    override fun uninstall(app: AppEntry) = Unit
    override fun showInfo(app: AppEntry) = Unit
    override fun openSettings() = Unit
    override fun setFlashlight(on: Boolean?): Boolean? = null
    override fun volumePercent() = 0
    override fun setVolumePercent(percent: Int) = Unit
    override fun brightnessPercent() = 0
    override fun setBrightnessPercent(percent: Int) = Outcome.DONE
    override fun setRinger(mode: RingerMode) = Outcome.DONE
    override fun ledStatus(): List<Pair<String, String>>? = null
    override fun openLedSettings() = false
    override fun startTimer(seconds: Int, label: String?) = false
    override fun showTimers() = false
    override fun nextAlarm(): java.time.LocalDateTime? = null
    override fun setAlarm(spec: AlarmSpec) = false
    override fun showAlarms() = false
    override fun dismissAlarm(target: AlarmTarget) = false
    override fun snoozeAlarm() = false
    override fun openAtc(airport: String?, tab: AtcTab?): Boolean {
        if (available) opened += airport to tab
        return available
    }
}

class AtcTest {
    private fun fits(lines: List<AtcLine>) =
        lines.forEach { assertTrue(it.text.length <= AtcFormat.WIDTH, "too wide (${it.text.length}): '${it.text}'") }

    private val sfo = AirportDb.parseLine(
        "KSFO\tSan Francisco International Airport\t37.6198\t-122.3748\t13\tL\tSFO\t" +
            "APP=128.325 ATIS=113.7 CLD=118.2 DEP=120.9 GND=121.8 TWR=120.5 UNIC=122.95",
    )!!
    private val oak = AirportDb.parseLine(
        "KOAK\tMetropolitan Oakland International Airport\t37.7213\t-122.2207\t9\tL\tOAK\tATIS=128.5 GND=121.75 TWR=118.3",
    )!!
    private val hwd = AirportDb.parseLine("KHWD\tHayward Executive Airport\t37.6589\t-122.1217\t52\tM\tHWD\tTWR=119 GND=121.4")!!
    private val ctaf = AirportDb.parseLine("0Q9\tSonoma Skypark\t38.2577\t-122.4339\t20\tS\t\tCTAF=122.8")!!
    private val heathrow = AirportDb.parseLine(
        "EGLL\tLondon Heathrow Airport\t51.4707\t-0.4599\t83\tL\tLHR\tATIS=128.075 GND=121.9 TWR=118.5 TWR=118.7",
    )!!
    private val all = listOf(ctaf, heathrow, hwd, oak, sfo)
    private val sanMateo = Observer(37.5630, -122.3255)
    private val now = Instant.parse("2026-12-12T07:20:00Z")

    // -- command --------------------------------------------------------------

    @Test
    fun atcTakesAnAirportAndATab() {
        assertEquals(Command.Atc(null, null), CommandParser.parse("atc"))
        assertEquals(Command.Atc("KSFO", null), CommandParser.parse("atc ksfo"))
        assertEquals(Command.Atc("SFO", null), CommandParser.parse("ATC sfo"))
        assertEquals(Command.Atc(null, AtcTab.WX), CommandParser.parse("atc metar"))
        assertEquals(Command.Atc("EGLL", AtcTab.FREQ), CommandParser.parse("atc egll freq"))
        assertEquals(Command.Atc("EGLL", AtcTab.WX), CommandParser.parse("atc wx egll"))
        assertEquals(Command.Atc(null, AtcTab.NEAR), CommandParser.parse("atc near"))
        assertIs<Command.Usage>(CommandParser.parse("atc san francisco"))
        assertIs<Command.Usage>(CommandParser.parse("atc k"))
    }

    @Test
    fun atcOpensTheApp() {
        val actions = AtcActions()
        CommandRunner(actions) { 0L }.run("atc ksfo wx", emptyList())
        assertEquals(listOf<Pair<String?, AtcTab?>>("KSFO" to AtcTab.WX), actions.opened)
        val down = CommandRunner(AtcActions(available = false)) { 0L }.run("atc", emptyList())
        assertTrue(down.lines.any { it.text == "atc: not available" })
    }

    @Test
    fun helpFits() = CommandRunner.HELP.forEach { assertTrue(it.length <= 22, "help too wide: '$it'") }

    // -- airport list -------------------------------------------------------

    @Test
    fun parsesTheBundledList() {
        val file = listOf(File("../app/src/main/assets/airports.tsv"), File("app/src/main/assets/airports.tsv"))
            .firstOrNull { it.exists() } ?: return
        val airports = file.useLines { AirportDb.parse(it) }
        assertTrue(airports.size > 5000, "only ${airports.size} airports")
        val ksfo = assertNotNull(AirportDb.find(airports, "sfo"))
        assertEquals("KSFO", ksfo.ident)
        assertTrue(ksfo.towered)
        assertEquals("EGLL", AirportDb.find(airports, "LHR")?.ident)
        // Every airport's nearest-list row fits.
        fits(airports.map { AtcFormat.nearRow(Nearby(it, 999.4, 359.0), null) })
        fits(airports.flatMap { AtcFormat.radio(it, it.primary) })
    }

    @Test
    fun findsByIcaoIataOrFaaCode() {
        assertEquals(sfo, AirportDb.find(all, "KSFO"))
        assertEquals(sfo, AirportDb.find(all, "sfo"))
        assertEquals(heathrow, AirportDb.find(all, "lhr"))
        assertEquals(ctaf, AirportDb.find(all, "0q9"))
        assertNull(AirportDb.find(all, "ZZZZ"))
    }

    @Test
    fun primaryIsTowerElseCtaf() {
        assertEquals(Freq("TWR", 120.5), sfo.primary)
        assertEquals(Freq("CTAF", 122.8), ctaf.primary)
        assertEquals(listOf("ATIS", "CLD", "GND", "TWR", "UNIC", "DEP", "APP"), sfo.sortedFreqs.map { it.kind })
        assertEquals("119.000", Freq("TWR", 119.0).text)
    }

    @Test
    fun nearestIsSortedByDistance() {
        val near = AirportDb.nearest(all, sanMateo, 3)
        assertEquals("KSFO", near.first().airport.ident)
        assertEquals(setOf("KSFO", "KOAK", "KHWD"), near.map { it.airport.ident }.toSet())
        val sfoLeg = near.first()
        assertTrue(sfoLeg.distanceNm in 4.0..5.5, "${sfoLeg.distanceNm}")
        assertEquals("NW", Geo.compass(sfoLeg.bearingDeg))
        assertTrue(AirportDb.nearest(all, sanMateo, 10) { it.towered }.none { it.airport == ctaf })
    }

    @Test
    fun geoMatchesKnownDistances() {
        // JFK to LHR is about 2,999 nm great circle.
        val d = Geo.distanceNm(40.6413, -73.7781, 51.4700, -0.4543)
        assertTrue(d in 2980.0..3010.0, "$d")
        assertEquals("E", Geo.compass(90.0))
        assertEquals("N", Geo.compass(359.0))
        assertEquals("SW", Geo.compass(225.0))
    }

    // -- METAR --------------------------------------------------------------

    @Test
    fun parsesAUsMetar() {
        val m = assertNotNull(Metar.parse("METAR KSFO 120656Z 29012G20KT 1 1/2SM -RA BR FEW008 BKN015 OVC030 12/M01 A3002 RMK AO2"))
        assertEquals("KSFO", m.station)
        assertEquals(12, m.day)
        assertEquals(290, m.windDir)
        assertEquals(12, m.windKt)
        assertEquals(20, m.gustKt)
        assertEquals(1.5, m.visSm)
        assertEquals(listOf("-RA", "BR"), m.weather)
        assertEquals(1500, m.ceilingFt)
        assertEquals(12, m.tempC)
        assertEquals(-1, m.dewC)
        assertEquals(30.02, m.altimInHg)
        assertEquals(FlightCategory.IFR, m.category)
        assertEquals(Instant.parse("2026-12-12T06:56:00Z"), m.observedAt(now))
        assertEquals("light rain", WxWords.describe("-RA"))
        assertEquals("heavy thunderstorm rain", WxWords.describe("+TSRA"))
    }

    @Test
    fun parsesAnIcaoMetar() {
        val m = assertNotNull(Metar.parse("EGLL 120650Z AUTO 24008MPS 9999 SCT040 07/03 Q1012 NOSIG"))
        assertEquals(16, m.windKt)
        assertTrue(m.visPlus)
        assertEquals(1012, m.altimHpa)
        assertEquals(FlightCategory.VFR, m.category)
        val cavok = assertNotNull(Metar.parse("LFPG 120700Z VRB02KT CAVOK M02/M04 Q1030"))
        assertNull(cavok.windDir)
        assertEquals("variable 2kt", AtcFormat.wind(cavok))
        assertEquals(-2, cavok.tempC)
        assertEquals(FlightCategory.VFR, cavok.category)
    }

    @Test
    fun categories() {
        assertEquals(FlightCategory.LIFR, Metar.parse("KSFO 120656Z 00000KT 1/4SM FG VV002 10/10 A3000")?.category)
        assertEquals(FlightCategory.MVFR, Metar.parse("KSFO 120656Z 00000KT 10SM BKN025 10/05 A3000")?.category)
        assertEquals("calm", AtcFormat.wind(Metar.parse("KSFO 120656Z 00000KT 10SM CLR 10/05 A3000")!!))
    }

    @Test
    fun observedLastMonth() {
        val m = Metar.parse("KSFO 302356Z 00000KT 10SM CLR 10/05 A3000")!!
        assertEquals(Instant.parse("2026-11-30T23:56:00Z"), m.observedAt(Instant.parse("2026-12-01T00:10:00Z")))
    }

    @Test
    fun splitsATafIntoGroups() {
        val taf = AtcFormat.splitTaf(
            "TAF KSFO 120520Z 1206/1312 29012KT P6SM FEW010 FM121500 VRB04KT P6SM SCT015 " +
                "TEMPO 1215/1218 BKN008 PROB30 TEMPO 1220/1224 -RA",
        )
        assertEquals(
            listOf(
                "TAF KSFO 120520Z 1206/1312 29012KT P6SM FEW010",
                "FM121500 VRB04KT P6SM SCT015",
                "TEMPO 1215/1218 BKN008",
                "PROB30 TEMPO 1220/1224 -RA",
            ),
            taf,
        )
    }

    // -- screens ------------------------------------------------------------

    private val metar = Metar.parse("KSFO 120656Z 29012G20KT 10SM FEW008 SCT150 BKN200 BKN250 12/M01 A3002 RMK AO2 SLP165 T01221011")!!

    @Test
    fun everyTabFits() {
        val input = AtcInput(
            airports = all,
            location = sanMateo,
            selected = sfo,
            weather = AtcWeather(
                "KSFO",
                metar,
                AtcFormat.splitTaf("TAF KSFO 120520Z 1206/1312 29012KT P6SM FEW010 FM121500 VRB04KT P6SM SCT015 WS020/27045KT"),
                now,
            ),
        )
        AtcTab.entries.forEach { fits(AtcFormat.lines(input, it, now)) }
        fits(AtcFormat.lines(AtcInput(airports = all, locationProblem = "allow location (tap)"), AtcTab.NEAR, now))
        fits(AtcFormat.lines(AtcInput(airports = all, selected = heathrow, notFound = "ABCD"), AtcTab.FREQ, now))
        fits(AtcFormat.lines(AtcInput(airports = all, selected = sfo, weather = AtcWeather("KSFO", problem = "wx: offline (tap)")), AtcTab.WX, now))
    }

    @Test
    fun nearListsTowerFrequencies() {
        val lines = AtcFormat.lines(AtcInput(airports = all, location = sanMateo, selected = oak), AtcTab.NEAR, now)
        val row = lines.first { it.text.startsWith(" KSFO") }
        assertEquals(" KSFO 4.1nm NW TWR  120.500", row.text)
        assertEquals(AtcTap.Select("KSFO"), row.tap)
        assertEquals(AtcLine.Kind.ACTIVE, lines.first { it.text.startsWith(" KOAK") }.kind)
    }

    @Test
    fun freqShowsTheRadioAndListenLinks() {
        val lines = AtcFormat.lines(AtcInput(airports = all, selected = sfo, tuned = Freq("GND", 121.8)), AtcTab.FREQ, now)
        val texts = lines.map { it.text }
        assertTrue(" |   [ 121.800 ]  MHz     |" in texts, texts.joinToString("\n"))
        assertTrue(">GND   121.800  <" in texts, texts.joinToString("\n"))
        assertEquals(AtcTap.ListenWeb, lines.first { it.text == " > liveatc.net feeds" }.tap)
        assertEquals(AtcTap.GetApp, lines.first { it.text == " > get liveatc app" }.tap)
        assertEquals("https://www.liveatc.net/search/?icao=ksfo", AtcLinks.liveAtcSearch("KSFO"))
    }

    @Test
    fun wxDecodesTheMetar() {
        val lines = AtcFormat.lines(AtcInput(airports = all, selected = sfo, weather = AtcWeather("KSFO", metar)), AtcTab.WX, now)
        val texts = lines.map { it.text }
        assertEquals("-- KSFO metar 24m ago ------", texts.first())
        assertTrue(" [VFR]  0656z" in texts, texts.joinToString("\n"))
        assertTrue(" wind   290° W 12kt g20" in texts, texts.joinToString("\n"))
        assertTrue(" vis    10 sm" in texts, texts.joinToString("\n"))
        assertTrue(" ceil   20000ft" in texts, texts.joinToString("\n"))
        assertTrue(" altim  30.02 inHg" in texts, texts.joinToString("\n"))
    }

    @Test
    fun wrapBreaksOnWords() {
        assertEquals(listOf("San Francisco", "International", "Airport"), AtcFormat.wrap("San Francisco International Airport", 14))
        assertEquals(listOf("abcde", "fgh"), AtcFormat.wrap("abcdefgh", 5))
    }
}
