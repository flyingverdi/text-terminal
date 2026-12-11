package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignalTest {
    private val serving = CellTower(
        tech = "LTE", registered = true, plmn = "310-260", area = 12345, cellId = 123456789L,
        pci = 301, channel = 66986, band = 66, dbm = -95, quality = -10, snr = 12.5, level = 3,
    )
    private val neighbour = CellTower(tech = "LTE", registered = false, pci = 77, channel = 5110, dbm = -110, level = 1)
    private val nr = CellTower(tech = "NR", registered = false, pci = 1007, channel = 650016, band = 77, dbm = -101, quality = -12, snr = -3.0, level = 2)

    private val sats = listOf(
        Satellite(Constellation.GPS, 12, 38.4, 45.0, 270.0, usedInFix = true, carrierHz = 1575.42e6),
        Satellite(Constellation.GALILEO, 5, 44.0, 70.0, 10.0, usedInFix = true, carrierHz = 1176.45e6),
        Satellite(Constellation.GLONASS, 3, 15.0, 5.0, 180.0, usedInFix = false, carrierHz = 1602.0e6),
        Satellite(Constellation.BEIDOU, 130, 25.0, -2.0, 359.6, usedInFix = false),
    )

    private val nets = listOf(
        WifiNetwork("coffee shop guest network", "aa:bb:cc:dd:ee:01", -81, 2437),
        WifiNetwork("home", "aa:bb:cc:dd:ee:02", -48, 5180, widthMhz = 80, connected = true),
        WifiNetwork("", "aa:bb:cc:dd:ee:03", -70, 6115),
    )

    private val devices = listOf(
        BtDevice(null, "4C:11:22:33:9A:1F", -90),
        BtDevice("Pixel Buds Pro with a long name", "00:11:22:33:44:55", -52),
    )

    private val full = SignalSnapshot(
        cells = SignalPart(listOf(neighbour, serving, nr)),
        satellites = SignalPart(sats),
        fix = GnssFix(4.4, 3),
        wifi = SignalPart(nets),
        bluetooth = SignalPart(devices),
    )

    private fun texts(lines: List<SignalLine>) = lines.map { it.text }

    @Test
    fun everyLineFitsTheScreen() {
        val lines = SignalFormat.lines(full)
        assertTrue(lines.size > 15)
        lines.forEach { assertTrue(it.text.length <= SignalFormat.WIDTH, "too wide (${it.text.length}): '${it.text}'") }
    }

    @Test
    fun extremeValuesStillFit() {
        val wild = SignalSnapshot(
            cells = SignalPart(listOf(CellTower("WCDMA", true, "001-01", Int.MAX_VALUE, Long.MAX_VALUE, 511, 999999, 999, -140, -24, -23.4, 4))),
            satellites = SignalPart(listOf(Satellite(Constellation.UNKNOWN, 999, 63.0, -90.0, 359.9, true, 2492e6))),
            fix = GnssFix(12345.0, 99999),
            wifi = SignalPart(listOf(WifiNetwork("x".repeat(32), "b", -100, 60480))),
            bluetooth = SignalPart(listOf(BtDevice("y".repeat(40), "zz", -127))),
        )
        SignalFormat.lines(wild).forEach { assertTrue(it.text.length <= SignalFormat.WIDTH, "too wide: '${it.text}'") }
    }

    @Test
    fun headersFillTheWidthAndShowCounts() {
        val h = SignalFormat.header("cell", "3")
        assertEquals("-- cell 3 " + "-".repeat(18), h.text)
        assertEquals(SignalFormat.WIDTH, h.text.length)
        assertEquals(SignalLine.Kind.HEADER, h.kind)
        assertEquals("-- gnss 2/4 ", SignalFormat.lines(full, setOf(SignalSection.GNSS))[0].text.take(12))
    }

    @Test
    fun servingCellComesFirstWithItsId() {
        val lines = SignalFormat.cell(SignalPart(listOf(neighbour, serving, nr)))
        assertEquals(
            listOf(
                "-- cell 3 ------------------",
                "*LTE  b66 pci301 ch66986",
                "  ###. -95dBm q-10 snr12.5",
                "  310-260 a12345 id123456789",
                " NR   b77 pci1007 ch650016",
                "  ##.. -101dBm q-12 snr-3",
                " LTE  pci77 ch5110",
                "  #... -110dBm",
            ),
            texts(lines),
        )
        assertEquals(SignalLine.Kind.ACTIVE, lines[1].kind)
        assertEquals(SignalLine.Kind.ROW, lines[4].kind)
    }

    @Test
    fun cellWithUnknownSignal() {
        val lines = SignalFormat.cell(SignalPart(listOf(CellTower("GSM", false))))
        assertEquals(" GSM", lines[1].text)
        assertEquals("  .... --dBm", lines[2].text)
    }

    @Test
    fun satellitesUsedInTheFixComeFirstThenByStrength() {
        val lines = SignalFormat.gnss(SignalPart(sats), GnssFix(4.4, 3))
        assertEquals(
            listOf(
                "-- gnss 2/4 ----------------",
                "  fix ±4m 3s ago",
                "*GAL   5 L5 e70 a10  44 ###",
                "*GPS  12 L1 e45 a270 38 ##",
                " BDS 130    e-2 a0   25 #",
                " GLO   3 G1 e5  a180 15",
            ),
            texts(lines),
        )
        assertEquals(SignalLine.Kind.ACTIVE, lines[1].kind)
        assertEquals(SignalLine.Kind.ACTIVE, lines[2].kind)
        assertEquals(SignalLine.Kind.ROW, lines[4].kind)
        assertEquals(SignalLine.Kind.DIM, lines[5].kind)
    }

    @Test
    fun noFixYet() {
        val lines = SignalFormat.gnss(SignalPart(sats.map { it.copy(usedInFix = false) }), null)
        assertEquals("  no fix yet", lines[1].text)
        assertEquals("-- gnss 0/4 ----------------", lines[0].text)
    }

    @Test
    fun gnssBands() {
        assertEquals("L1", SignalFormat.band(1575.42e6))
        assertEquals("L1", SignalFormat.band(1561.098e6))
        assertEquals("G1", SignalFormat.band(1602.5625e6))
        assertEquals("L2", SignalFormat.band(1227.6e6))
        assertEquals("L5", SignalFormat.band(1176.45e6))
        assertEquals("E5", SignalFormat.band(1207.14e6))
        assertEquals("E6", SignalFormat.band(1278.75e6))
        assertEquals("", SignalFormat.band(null))
        assertEquals("", SignalFormat.band(0.0))
        assertEquals("?", SignalFormat.band(100e6))
    }

    @Test
    fun cn0Bars() {
        assertEquals("", SignalFormat.cn0Bar(12.0))
        assertEquals("#", SignalFormat.cn0Bar(20.0))
        assertEquals("##", SignalFormat.cn0Bar(38.0))
        assertEquals("####", SignalFormat.cn0Bar(60.0))
    }

    @Test
    fun connectedWifiComesFirstThenByStrength() {
        val lines = SignalFormat.wifi(SignalPart(nets))
        assertEquals(
            listOf(
                "-- wifi 3 ------------------",
                "*home           -48 ch36  5G",
                " (hidden)       -70 ch33  6G",
                " coffee shop~   -81 ch6   2G",
            ),
            texts(lines),
        )
        assertEquals(listOf(SignalLine.Kind.ACTIVE, SignalLine.Kind.ROW, SignalLine.Kind.DIM), lines.drop(1).map { it.kind })
    }

    @Test
    fun wifiChannels() {
        assertEquals(1, SignalFormat.wifiChannel(2412))
        assertEquals(13, SignalFormat.wifiChannel(2472))
        assertEquals(14, SignalFormat.wifiChannel(2484))
        assertEquals(36, SignalFormat.wifiChannel(5180))
        assertEquals(165, SignalFormat.wifiChannel(5825))
        assertEquals(1, SignalFormat.wifiChannel(5955))
        assertEquals(233, SignalFormat.wifiChannel(7115))
        assertNull(SignalFormat.wifiChannel(60480))
        assertEquals("2G", SignalFormat.wifiBand(2437))
        assertEquals("6G", SignalFormat.wifiBand(6115))
    }

    @Test
    fun bluetoothByStrengthWithShortAddressesForUnnamed() {
        val lines = SignalFormat.bluetooth(SignalPart(devices))
        assertEquals(
            listOf(
                "-- bt 2 --------------------",
                " Pixel Buds Pro w~  -52 ####",
                " 4C:..:9A:1F        -90 ....",
            ),
            texts(lines),
        )
        assertEquals(SignalLine.Kind.DIM, lines[2].kind)
        assertEquals("ab", SignalFormat.shortAddress("ab"))
    }

    @Test
    fun problemsReplaceRows() {
        val s = SignalSnapshot(
            cells = SignalPart(problem = "allow location (tap)"),
            satellites = SignalPart(problem = "gps is off"),
            wifi = SignalPart(problem = "wifi is off"),
            bluetooth = SignalPart(problem = "bluetooth is off"),
        )
        val lines = SignalFormat.lines(s)
        assertEquals(
            listOf(
                "-- cell --------------------",
                "  allow location (tap)",
                "-- gnss --------------------",
                "  gps is off",
                "-- wifi --------------------",
                "  wifi is off",
                "-- bt ----------------------",
                "  bluetooth is off",
            ),
            texts(lines),
        )
        assertTrue(lines.filterIndexed { i, _ -> i % 2 == 1 }.all { it.kind == SignalLine.Kind.PROBLEM })
    }

    @Test
    fun emptySectionsSayScanningThenNothing() {
        assertEquals("  scanning...", SignalFormat.wifi(SignalPart(scanning = true))[1].text)
        assertEquals("  no networks", SignalFormat.wifi(SignalPart())[1].text)
        assertEquals("  no devices", SignalFormat.bluetooth(SignalPart())[1].text)
        assertEquals("  no cells heard", SignalFormat.cell(SignalPart())[1].text)
    }

    @Test
    fun oneSectionOnly() {
        val lines = SignalFormat.lines(full, setOf(SignalSection.WIFI))
        assertEquals("-- wifi 3 ------------------", lines[0].text)
        assertTrue(lines.none { it.text.startsWith("-- cell") })
    }

    @Test
    fun sectionNames() {
        assertEquals(SignalSection.GNSS, SignalSection.named("GPS"))
        assertEquals(SignalSection.BLUETOOTH, SignalSection.named("ble"))
        assertNull(SignalSection.named("fm"))
    }

    @Test
    fun barsClamp() {
        assertEquals("....", SignalFormat.bars(-1))
        assertEquals("##..", SignalFormat.bars(2))
        assertEquals("####", SignalFormat.bars(9))
        assertEquals(4, SignalFormat.rssiLevel(-40))
        assertEquals(0, SignalFormat.rssiLevel(-95))
    }
}
