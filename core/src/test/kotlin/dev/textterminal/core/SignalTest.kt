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
    fun sectionsAreSeparatedByABlankLine() {
        val lines = SignalFormat.lines(full)
        val headers = lines.withIndex().filter { it.value.kind == SignalLine.Kind.HEADER }.map { it.index }
        assertEquals(4, headers.size)
        assertEquals(0, headers[0])
        headers.drop(1).forEach { assertEquals("", lines[it - 1].text) }
    }

    @Test
    fun servingCellComesFirstWithCountsAndGrades() {
        val lines = SignalFormat.cell(SignalPart(listOf(neighbour, serving, nr)))
        assertEquals(
            listOf(
                "-- cell 3 ------------------",
                "  LTE 2  NR 1",
                "  rsrp fair  snr fair",
                "*LTE  b66 pci301 ch66986",
                "  ###. -95dBm q-10 snr12.5",
                "  310-260 a12345 id123456789",
                "  tower 482253 sector 21",
                "  b66 2100MHz",
                " neighbours",
                " NR   b77 pci1007 ch650016",
                "  ##.. -101dBm q-12 snr-3",
                " LTE  pci77 ch5110",
                "  #... -110dBm",
            ),
            texts(lines),
        )
        assertEquals(SignalLine.Kind.STAT, lines[1].kind)
        assertEquals(SignalLine.Kind.ACTIVE, lines[3].kind)
        assertEquals(3, lines[4].level)
        assertEquals(SignalLine.Kind.ROW, lines[9].kind)
    }

    @Test
    fun gradesFollowFieldTestSteps() {
        assertEquals("great", SignalFormat.rsrpGrade(-75))
        assertEquals("good", SignalFormat.rsrpGrade(-90))
        assertEquals("fair", SignalFormat.rsrpGrade(-100))
        assertEquals("poor", SignalFormat.rsrpGrade(-101))
        assertEquals("great", SignalFormat.snrGrade(25.0))
        assertEquals("good", SignalFormat.snrGrade(13.0))
        assertEquals("fair", SignalFormat.snrGrade(0.0))
        assertEquals("poor", SignalFormat.snrGrade(-0.5))
    }

    @Test
    fun cellWithUnknownSignal() {
        val lines = SignalFormat.cell(SignalPart(listOf(CellTower("GSM", false))))
        assertEquals(listOf("-- cell 1 ------------------", "  GSM 1", " GSM", "  .... --dBm"), texts(lines))
    }

    @Test
    fun gnssCountsEachConstellationThenListsSatellites() {
        val lines = SignalFormat.gnss(SignalPart(sats), GnssFix(4.4, 3, altitudeMeters = 121.6))
        assertEquals(
            listOf(
                "-- gnss 2/4 ----------------",
                "  fix ±4m alt 122m 3s ago",
                "  L5 yes (1)",
                "         ....N....",
                "     ....         ....",
                "   ...               ...",
                "   .                   .",
                "  .          E          .",
                "  .     G    +          .",
                "  .                     .",
                "   .                   .",
                "   ...               ..",
                "     ....         ....",
                "         ....r....",
                "  G gps  R glo  E gal",
                "  N up, E right; CAPS: used",
                "",
                "  sys used seen avg max",
                "  GPS    1    1  38  38",
                "  GAL    1    1  44  44",
                "  GLO    0    1  15  15",
                "  BDS    0    1  25  25",
                "  all    2    4  31  44",
                "  bands L5:1 L1:1 G1:1",
                "",
                " sys  id bd  el  az snr",
                "*GAL   5 L5  70  10  44 ###",
                "*GPS  12 L1  45 270  38 ##",
                " BDS 130     -2   0  25 #",
                " GLO   3 G1   5 180  15",
            ),
            texts(lines),
        )
        val o = 15 // lines before the table: fix, L5, the sky plot and its legend
        assertEquals(SignalLine.Kind.ACTIVE, lines[1].kind)
        assertEquals(SignalLine.Kind.COLUMNS, lines[o + 2].kind)
        assertEquals(SignalLine.Kind.STAT, lines[o + 3].kind)
        assertEquals(SignalLine.Kind.ACTIVE, lines[o + 11].kind)
        assertEquals(3, lines[o + 11].level)
        assertEquals(SignalLine.Kind.ROW, lines[o + 13].kind)
        assertEquals(SignalLine.Kind.DIM, lines[o + 14].kind)
        assertEquals(null, lines[o + 14].level)
        // The sys column takes its constellation's colour in both tables.
        assertEquals(listOf(Span(2, 5, Tint.GREEN)), lines[o + 3].spans)
        assertEquals(listOf(Span(1, 4, Tint.PURPLE)), lines[o + 11].spans)
    }

    @Test
    fun constellationStatsSortByUsedThenSeen() {
        val many = List(8) { Satellite(Constellation.BEIDOU, it + 1, 30.0, 10.0, 10.0, usedInFix = false) } +
            List(3) { Satellite(Constellation.GPS, it + 1, 40.0 + it, 10.0, 10.0, usedInFix = it < 2) } +
            List(5) { Satellite(Constellation.GALILEO, it + 1, 20.0, 10.0, 10.0, usedInFix = false) }
        val stats = SignalFormat.constellationStats(many)
        assertEquals(listOf(Constellation.GPS, Constellation.BEIDOU, Constellation.GALILEO), stats.map { it.constellation })
        assertEquals(SignalFormat.ConstellationStats(Constellation.GPS, used = 2, seen = 3, avgCn0 = 41, maxCn0 = 42), stats[0])
        assertEquals(8, stats[1].seen)
    }

    @Test
    fun noFixYet() {
        val lines = SignalFormat.gnss(SignalPart(sats.map { it.copy(usedInFix = false) }), null)
        assertEquals("  no fix yet", lines[1].text)
        assertEquals("-- gnss 0/4 ----------------", lines[0].text)
    }

    @Test
    fun fixWithoutAltitude() {
        assertEquals("  fix ±4m now", SignalFormat.gnss(SignalPart(sats), GnssFix(4.0, 0))[1].text)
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
    fun wifiCountsBandsAndBusyChannelsThenLists() {
        val lines = SignalFormat.wifi(SignalPart(nets + WifiNetwork("neighbour", "aa:bb:cc:dd:ee:04", -75, 2437)))
        assertEquals(
            listOf(
                "-- wifi 4 ------------------",
                "  2G 2  5G 1  6G 1",
                "  busy ch6:2",
                "",
                " channels (quiet = green)",
                "  2.4GHz",
                "          # # #",
                "        # # # # #",
                "      # # # # # # #",
                "  . # # # # # # # # # . . .",
                "  1         6         11",
                "  5GHz networks per channel",
                "  36-48:   1 1 1 0",
                "  149-165: 0 0 0 0 0",
                "  best: 2.4G ch1  5G ch48",
                "",
                " ssid             dBm  ch bd",
                "*home             -48  36 5G",
                " (hidden)         -70  33 6G",
                " neighbour        -75   6 2G",
                " coffee shop gu~  -81   6 2G",
            ),
            texts(lines),
        )
        assertEquals(
            listOf(SignalLine.Kind.ACTIVE, SignalLine.Kind.ROW, SignalLine.Kind.ROW, SignalLine.Kind.DIM),
            lines.drop(17).map { it.kind },
        )
        assertEquals(listOf(4, 2, 2, 1), lines.drop(17).map { it.level })
    }

    @Test
    fun noBusyLineWhenEveryChannelHasOneNetwork() {
        assertTrue(SignalFormat.wifi(SignalPart(nets)).none { it.text.startsWith("  busy") })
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
    fun bluetoothCountsThenListsByStrength() {
        val lines = SignalFormat.bluetooth(SignalPart(devices))
        assertEquals(
            listOf(
                "-- bt 2 --------------------",
                "  named 1  unnamed 1",
                "  near 1  far 1",
                " name               dBm",
                " Pixel Buds Pro w~  -52 ####",
                " 4C:..:9A:1F        -90 ....",
            ),
            texts(lines),
        )
        assertEquals(SignalLine.Kind.DIM, lines[5].kind)
        assertEquals(4, lines[4].level)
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
                "",
                "-- gnss --------------------",
                "  gps is off",
                "",
                "-- wifi --------------------",
                "  wifi is off",
                "",
                "-- bt ----------------------",
                "  bluetooth is off",
            ),
            texts(lines),
        )
        assertEquals(4, lines.count { it.kind == SignalLine.Kind.PROBLEM })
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

    // -- charts and extras -------------------------------------------------

    @Test
    fun skyPlotPutsSatellitesWhereTheyAre() {
        val plot = SignalCharts.skyPlot(
            listOf(
                Satellite(Constellation.GPS, 1, 40.0, 90.0, 0.0, usedInFix = true), // straight up
                Satellite(Constellation.GALILEO, 2, 30.0, 0.0, 90.0, usedInFix = false), // east horizon
                Satellite(Constellation.BEIDOU, 3, 30.0, 0.0, 180.0, usedInFix = true), // south horizon
                Satellite(Constellation.GLONASS, 4, 30.0, -5.0, 0.0, usedInFix = false), // below: not drawn
            ),
        )
        val rows = plot.map { it.text }
        assertEquals(SignalCharts.SKY_RY * 2 + 1, rows.size)
        assertEquals('G', rows[SignalCharts.SKY_RY][2 + SignalCharts.SKY_RX])
        assertEquals('e', rows[SignalCharts.SKY_RY][2 + SignalCharts.SKY_RX * 2])
        assertEquals('C', rows.last()[2 + SignalCharts.SKY_RX])
        assertEquals('N', rows.first()[2 + SignalCharts.SKY_RX])
        assertTrue(rows.none { 'r' in it || 'R' in it })
        assertTrue(Span(2 + SignalCharts.SKY_RX, 3 + SignalCharts.SKY_RX, Tint.GREEN) in plot[SignalCharts.SKY_RY].spans)
        plot.forEach { assertTrue(it.text.length <= SignalFormat.WIDTH) }
    }

    @Test
    fun usedAndStrongerSatelliteWinsASharedSpot() {
        val plot = SignalCharts.skyPlot(
            listOf(
                Satellite(Constellation.GLONASS, 1, 45.0, 90.0, 0.0, usedInFix = false),
                Satellite(Constellation.GPS, 2, 20.0, 89.0, 0.0, usedInFix = true),
            ),
        )
        assertEquals('G', plot[SignalCharts.SKY_RY].text[2 + SignalCharts.SKY_RX])
    }

    @Test
    fun compassRibbonSitsOverTheSkyPlot() {
        val sats = listOf(Satellite(Constellation.GPS, 1, 40.0, 30.0, 90.0, usedInFix = true))
        val mid = 2 + SignalCharts.SKY_RX
        val ribbon = SignalCharts.skyRibbon(Facing(90.0))
        ribbon.forEach { assertTrue(it.text.length <= SignalFormat.WIDTH, "too wide: '${it.text}'") }
        assertEquals('E', ribbon[0].text[mid], ribbon[0].text)
        assertEquals('^', ribbon[1].text[mid])
        assertTrue(ribbon[1].text.endsWith("^ 090 E"), ribbon[1].text)
        assertTrue(ribbon[0].text.startsWith("  <N"), ribbon[0].text) // north is off the strip, to the left

        // The phone's direction on the horizon ring: east is the right end of the middle row.
        val plot = SignalCharts.skyPlot(emptyList(), facing = 90.0)
        assertEquals('*', plot[SignalCharts.SKY_RY].text[2 + SignalCharts.SKY_RX * 2])

        val lines = SignalFormat.gnss(SignalPart(sats), null, facing = Facing(90.0)).map { it.text }
        val top = lines.indexOfFirst { it.endsWith("^ 090 E") }
        assertTrue(top > 0, lines.joinToString("\n"))
        assertEquals('N', lines[top + 1][mid]) // the plot follows right under the ribbon
        assertTrue("  * where the phone points" in lines)
        lines.forEach { assertTrue(it.length <= SignalFormat.WIDTH, "too wide: '$it'") }
        val none = SignalFormat.gnss(SignalPart(sats), null).map { it.text }
        assertTrue(none.none { '^' in it || "phone points" in it }, none.joinToString("\n"))
    }

    @Test
    fun skyLegendWrapsAndOnlyNamesWhatIsUp() {
        val all = Constellation.entries.map { Satellite(it, 1, 30.0, 20.0, 0.0, false) }
        val legend = SignalCharts.skyLegend(all, SignalFormat.WIDTH)
        assertTrue(legend.size >= 3)
        legend.forEach { assertTrue(it.text.length <= SignalFormat.WIDTH, it.text) }
        assertEquals(Span(2, 3, Tint.GREEN), legend[0].spans[0])
        assertEquals(emptyList(), SignalCharts.skyLegend(emptyList(), SignalFormat.WIDTH))
    }

    @Test
    fun sparklineAveragesEachSliceAndLeavesGaps() {
        val now = SignalCharts.HISTORY_MS
        val values = listOf(0L to -120, 1L to -120, now / 2 to -75, now to -75)
        val line = SignalCharts.sparkline(values, now, 4, -120, -75)
        assertEquals("_ ##", line)
        assertEquals("", SignalCharts.sparkline(emptyList(), now, 0, -120, -75))
        assertEquals(listOf(Span(10, 11, Tint.RED), Span(12, 13, Tint.GREEN), Span(13, 14, Tint.GREEN)), SignalCharts.sparkSpans(line, 10))
    }

    private val now = 1_000_000L
    private val history = (0 until 120).map { SignalSample(now - 600_000 + it * 5000L, -110 + it / 4, -70 + (it % 20)) }

    @Test
    fun cellShowsStrengthHistoryTowerAndHandoffs() {
        val lines = SignalFormat.cell(
            SignalPart(listOf(serving.copy(timingAdvance = 5))),
            history,
            listOf(Handoff(now - 30_000, "LTE 77", "LTE 301"), Handoff(now - 400_000, "NR 1007", "LTE 77")),
            now,
        )
        assertEquals(
            listOf(
                "-- cell 1 ------------------",
                "  LTE 1",
                "  rsrp fair  snr fair",
                "  cell .:::---===+++***  -81",
                "  10m  lo -110 hi -81",
                "*LTE  b66 pci301 ch66986",
                "  ###. -95dBm q-10 snr12.5",
                "  310-260 a12345 id123456789",
                "  tower 482253 sector 21",
                "  b66 2100MHz ta5 ~390m",
                "",
                " handoffs 2  (10m: 2)",
                "  30s  LTE 77 > LTE 301",
                "  6m   NR 1007 > LTE 77",
            ),
            texts(lines),
        )
        assertEquals(Tint.GREEN, lines[3].spans.last().tint) // -81 is strong for a cell
    }

    @Test
    fun bandFrequencies() {
        assertEquals("600", SignalCharts.bandMhz("LTE", 71))
        assertEquals("3700", SignalCharts.bandMhz("NR", 77))
        assertEquals("39G", SignalCharts.bandMhz("NR", 260))
        assertNull(SignalCharts.bandMhz("GSM", 2))
        assertTrue(texts(SignalFormat.cell(SignalPart(listOf(nr.copy(registered = true))))).contains("  n77 3700MHz"))
    }

    @Test
    fun gnssExtrasShowMotionTtffAndL5() {
        val fix = GnssFix(4.0, 1, 120.0, speedMps = 13.4, bearingDegrees = 271.0, verticalAccuracyMeters = 6.0)
        val imperial = texts(SignalFormat.gnss(SignalPart(sats), fix, ttffMillis = 31_200, units = Units.IMPERIAL))
        assertEquals(listOf("  fix ±4m alt 120m now", "  spd 30mph hdg 271 v±6m", "  ttff 31.2s  L5 yes (1)"), imperial.subList(1, 4))
        val metric = texts(SignalFormat.gnss(SignalPart(sats), fix.copy(speedMps = 0.2), units = Units.METRIC))
        assertEquals("  spd 1km/h v±6m", metric[2]) // standing still: no heading
        val noL5 = sats.filter { SignalFormat.band(it.carrierHz) != "L5" }
        assertEquals("  L5 no", texts(SignalFormat.gnss(SignalPart(noL5), null))[2])
        val noFreq = sats.map { it.copy(carrierHz = null) }
        assertEquals("  L5 ?", texts(SignalFormat.gnss(SignalPart(noFreq), null))[2])
    }

    @Test
    fun wifiQuietestChannelWeighsLoudNetworksMore() {
        val loudOn1 = WifiNetwork("a", "1", -40, 2412)
        val faintOn6 = List(3) { WifiNetwork("b$it", "b$it", -89, 2437) }
        // One loud network outweighs three faint ones.
        assertEquals(11, SignalCharts.quietest(listOf(loudOn1) + faintOn6, SignalCharts.CLEAR_24, "2G"))
        assertEquals(6, SignalCharts.quietest(listOf(loudOn1, WifiNetwork("c", "c", -40, 2462)), SignalCharts.CLEAR_24, "2G"))
        // A wide 5 GHz channel fills every 20 MHz part of it.
        val wide = WifiNetwork("w", "w", -50, 5180, widthMhz = 80, centerMhz = 5210)
        assertEquals(listOf(1, 1, 1, 1), listOf(36, 40, 44, 48).map { SignalCharts.overlapping(listOf(wide), it, "5G") })
        assertEquals(149, SignalCharts.quietest(listOf(wide), SignalCharts.NON_DFS_5, "5G"))
    }

    @Test
    fun wifiStrengthHistoryShowsWhenConnected() {
        val lines = texts(SignalFormat.wifi(SignalPart(nets), history, now))
        assertTrue(lines.any { it.startsWith("  wifi ") && it.endsWith(" -51") }, lines.toString())
    }

    @Test
    fun logLineSaysWhatTappingDoes() {
        assertEquals(listOf("[log] tap to record a trip"), texts(SignalFormat.logLines(LogStatus())))
        assertEquals(
            listOf("[rec] 42 rows  tap to stop", "  file sigview-1211-2315.csv"),
            texts(SignalFormat.logLines(LogStatus(true, "sigview-1211-2315.csv", 42))),
        )
        assertEquals(
            listOf("[log] tap to record a trip", "  saved 42 rows to Download", "  file sigview-1211-2315.csv"),
            texts(SignalFormat.logLines(LogStatus(false, "sigview-1211-2315.csv", 42))),
        )
        val error = SignalFormat.logLines(LogStatus(error = "allow location first"))
        assertEquals(SignalLine.Kind.PROBLEM, error[1].kind)
        assertEquals(SignalLine.Kind.ACTION, error[0].kind)
    }

    @Test
    fun everythingFitsWithHistoryAndExtras() {
        val busy = full.copy(
            nowMillis = now, history = history, ttffMillis = 123_456,
            handoffs = List(9) { Handoff(now - it * 1000L, "WCDM 511", "LTE 1007") },
            fix = GnssFix(9999.0, 5, 8848.0, 99.0, 359.0, 999.0),
            cells = SignalPart(listOf(serving.copy(timingAdvance = 1282, band = 260, tech = "NR"))),
        )
        val lines = SignalFormat.lines(busy) + SignalFormat.logLines(LogStatus(true, "sigview-1211-2315.csv", 99999))
        lines.forEach { assertTrue(it.text.length <= SignalFormat.WIDTH, "too wide (${it.text.length}): '${it.text}'") }
        lines.flatMap { l -> l.spans.map { l to it } }.forEach { (l, span) ->
            assertTrue(span.start >= 0 && span.end <= l.text.length && span.start < span.end, "bad span $span in '${l.text}'")
        }
    }

    // -- log file ----------------------------------------------------------

    @Test
    fun logRowHasAValueForEveryColumn() {
        val s = full.copy(
            fix = GnssFix(4.4, 3, 121.6, 1.25, 90.0, latitude = 40.7128, longitude = -74.006),
            cells = SignalPart(listOf(serving.copy(timingAdvance = 5), neighbour)),
            wifi = SignalPart(listOf(WifiNetwork("cafe, \"free\"", "x", -60, 2412, connected = true))),
        )
        val row = SignalLog.row(s, 0L)
        assertEquals(
            "1970-01-01T00:00:00Z,40.712800,-74.006000,4.4,121.6,1.25,90,2,4,1," +
                "LTE,310-260,12345,123456789,301,66,66986,-95,-10,12.5,5,1,\"cafe, \"\"free\"\"\",-60,1,2",
            row,
        )
        assertEquals(SignalLog.HEADER.split(',').size, 26)
        val empty = SignalLog.row(SignalSnapshot(), 0L)
        assertEquals(26, empty.split(',').size)
    }

    @Test
    fun logFileNameAndCellKeys() {
        assertEquals("sigview-1211-2315.csv", SignalLog.fileName(1_765_494_900_000L, java.time.ZoneOffset.UTC))
        assertEquals("LTE 301", SignalLog.cellLabel(serving))
        assertEquals(SignalLog.cellKey(serving), SignalLog.cellKey(serving.copy(cellId = null, dbm = -100)))
        assertTrue(SignalLog.cellKey(serving) != SignalLog.cellKey(serving.copy(pci = 302)))
    }
}
