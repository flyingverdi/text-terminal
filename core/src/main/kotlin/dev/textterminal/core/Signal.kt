package dev.textterminal.core

import kotlin.math.roundToInt

/**
 * The `signal` side app: what every radio in the phone can hear right now.
 * The app fills a [SignalSnapshot] from Android's telephony, GNSS, Wi-Fi and
 * Bluetooth APIs; [SignalFormat] turns it into terminal lines. Keeping the
 * formatting here means it is tested without a phone.
 */
enum class SignalSection(val title: String, val names: List<String>) {
    CELL("cell", listOf("cell", "lte", "tower", "towers")),
    GNSS("gnss", listOf("gnss", "gps", "sat", "sats")),
    WIFI("wifi", listOf("wifi", "wlan")),
    BLUETOOTH("bt", listOf("bt", "ble", "bluetooth")),
    ;

    companion object {
        fun named(word: String): SignalSection? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/**
 * One cell the modem can see. Values Android reports as unavailable are null.
 * [quality] is RSRQ (LTE/NR), Ec/No (WCDMA) or null; [snr] is RSSNR for LTE
 * and SS-SINR for NR, in dB.
 */
data class CellTower(
    val tech: String,
    val registered: Boolean,
    /** `310-260`, or null for a neighbour that does not report it. */
    val plmn: String? = null,
    /** TAC or LAC. */
    val area: Int? = null,
    /** ECI, NCI or CID. */
    val cellId: Long? = null,
    /** PCI, PSC or BSIC: the short code that tells neighbours apart. */
    val pci: Int? = null,
    /** EARFCN, NR-ARFCN, UARFCN or ARFCN. */
    val channel: Int? = null,
    val band: Int? = null,
    val dbm: Int? = null,
    val quality: Int? = null,
    val snr: Double? = null,
    /** Android's 0 to 4 bars. */
    val level: Int = 0,
    /** LTE timing advance, in steps of about 78 m of distance to the tower. */
    val timingAdvance: Int? = null,
)

/** [letter] marks the constellation on the sky plot; [tint] colours it everywhere. */
enum class Constellation(val short: String, val letter: Char, val tint: Tint) {
    GPS("GPS", 'G', Tint.GREEN),
    GLONASS("GLO", 'R', Tint.RED),
    GALILEO("GAL", 'E', Tint.PURPLE),
    BEIDOU("BDS", 'C', Tint.YELLOW),
    QZSS("QZS", 'J', Tint.ORANGE),
    SBAS("SBS", 'S', Tint.MAGENTA),
    IRNSS("NAV", 'I', Tint.CYAN),
    UNKNOWN("???", '?', Tint.DIM),
}

data class Satellite(
    val constellation: Constellation,
    val svid: Int,
    /** Carrier-to-noise density, dB-Hz: the satellite's signal-to-noise. */
    val cn0: Double,
    val elevation: Double,
    val azimuth: Double,
    val usedInFix: Boolean,
    /** Carrier frequency in Hz, or null if the chip does not say. */
    val carrierHz: Double? = null,
)

/** The latest GNSS fix, if any. Each optional value is null when the chip gives none. */
data class GnssFix(
    val accuracyMeters: Double,
    val ageSeconds: Long,
    val altitudeMeters: Double? = null,
    val speedMps: Double? = null,
    /** Direction of travel, degrees clockwise from north. */
    val bearingDegrees: Double? = null,
    val verticalAccuracyMeters: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    /** 20, 40, 80, 160 or 320, or null. */
    val widthMhz: Int? = null,
    val connected: Boolean = false,
    /** Middle of a channel wider than 20 MHz, or null to use [frequencyMhz]. */
    val centerMhz: Int? = null,
)

data class BtDevice(val name: String?, val address: String, val rssi: Int)

/**
 * What one radio section shows: its rows, or why it has none. [problem] is a
 * short line such as "allow location" and is shown instead of rows.
 */
data class SignalPart<T>(val items: List<T> = emptyList(), val problem: String? = null, val scanning: Boolean = false)

/** One point of the strength history, taken every few seconds. Times are a monotonic clock in ms. */
data class SignalSample(val atMillis: Long, val cellDbm: Int? = null, val wifiRssi: Int? = null)

/** The phone moved from one serving cell to another. [from] and [to] are short labels like `LTE 301`. */
data class Handoff(val atMillis: Long, val from: String, val to: String)

/** The walk/drive log: off, recording into [file], or stopped with an [error]. */
data class LogStatus(val recording: Boolean = false, val file: String? = null, val rows: Int = 0, val error: String? = null)

data class SignalSnapshot(
    val cells: SignalPart<CellTower> = SignalPart(scanning = true),
    val satellites: SignalPart<Satellite> = SignalPart(scanning = true),
    val fix: GnssFix? = null,
    val wifi: SignalPart<WifiNetwork> = SignalPart(scanning = true),
    val bluetooth: SignalPart<BtDevice> = SignalPart(scanning = true),
    /** The same clock as [SignalSample.atMillis] and [Handoff.atMillis], for working out ages. */
    val nowMillis: Long = 0,
    val history: List<SignalSample> = emptyList(),
    val handoffs: List<Handoff> = emptyList(),
    /** Time to first fix since GPS was turned on, if it has fixed. */
    val ttffMillis: Long? = null,
    val units: Units = Units.METRIC,
    val log: LogStatus = LogStatus(),
)

/** Colours a part of a line; the screen maps them to Gotham. */
enum class Tint { GREEN, YELLOW, ORANGE, RED, CYAN, PURPLE, MAGENTA, DIM, BRIGHT }

/** Characters [start] until [end] of a line drawn in [tint]. */
data class Span(val start: Int, val end: Int, val tint: Tint)

/**
 * One line of the signal screen. [level] is the signal strength, 0 to 4:
 * the screen colours the line's `#` bar and its dBm figure from red to
 * green, so strength reads at a glance.
 */
data class SignalLine(val text: String, val kind: Kind, val level: Int? = null, val spans: List<Span> = emptyList()) {
    enum class Kind {
        HEADER,

        /** Column names above a table. */
        COLUMNS,

        /** Summary numbers at the top of a section. */
        STAT,

        /** The serving cell, a satellite used in the fix, the connected Wi-Fi. */
        ACTIVE,
        ROW,

        /** Second lines, weak signals and spacing. */
        DIM,
        PROBLEM,

        /** A line that does something when tapped, such as starting the log. */
        ACTION,
    }
}

object SignalFormat {
    /** Every line fits the Jelly Star's screen at the signal screen's 12sp font, like `hack`. */
    const val WIDTH = 28

    /** Lines for the chosen [sections], in the order of [SignalSection], with a blank line between them. */
    fun lines(s: SignalSnapshot, sections: Set<SignalSection> = SignalSection.entries.toSet(), facing: Facing? = null): List<SignalLine> =
        SignalSection.entries.filter { it in sections }.mapIndexed { i, section ->
            val body = when (section) {
                SignalSection.CELL -> cell(s.cells, s.history, s.handoffs, s.nowMillis)
                SignalSection.GNSS -> gnss(s.satellites, s.fix, s.ttffMillis, s.units, facing)
                SignalSection.WIFI -> wifi(s.wifi, s.history, s.nowMillis)
                SignalSection.BLUETOOTH -> bluetooth(s.bluetooth)
            }
            if (i == 0) body else listOf(BLANK) + body
        }.flatten()

    private val BLANK = SignalLine("", SignalLine.Kind.DIM)

    /** `-- cell 3 ------------------` filling [WIDTH]. */
    fun header(title: String, detail: String = ""): SignalLine {
        val head = "-- $title${if (detail.isEmpty()) "" else " $detail"} "
        return SignalLine(head.padEnd(WIDTH, '-').take(WIDTH), SignalLine.Kind.HEADER)
    }

    private fun <T> empty(part: SignalPart<T>, nothing: String): List<SignalLine> = when {
        part.problem != null -> listOf(SignalLine(fit("  ${part.problem}"), SignalLine.Kind.PROBLEM))
        part.items.isEmpty() -> listOf(SignalLine(if (part.scanning) "  scanning..." else "  $nothing", SignalLine.Kind.DIM))
        else -> emptyList()
    }

    private fun stat(text: String) = SignalLine(fit(text), SignalLine.Kind.STAT)
    private fun columns(text: String) = SignalLine(fit(text), SignalLine.Kind.COLUMNS)

    // -- cell --------------------------------------------------------------

    fun cell(
        part: SignalPart<CellTower>,
        history: List<SignalSample> = emptyList(),
        handoffs: List<Handoff> = emptyList(),
        now: Long = 0,
    ): List<SignalLine> {
        val towers = part.items.sortedWith(compareByDescending<CellTower> { it.registered }.thenByDescending { it.dbm ?: Int.MIN_VALUE })
        val out = mutableListOf(header("cell", if (towers.isEmpty()) "" else "${towers.size}"))
        out += empty(part, "no cells heard")
        if (part.problem != null || towers.isEmpty()) return out

        // `  LTE 3  NR 1`, then how good the serving cell is.
        out += stat("  " + towers.groupingBy { it.tech }.eachCount().entries.joinToString("  ") { "${it.key} ${it.value}" })
        towers.firstOrNull { it.registered }?.let { t ->
            val grades = listOfNotNull(t.dbm?.let { "rsrp ${rsrpGrade(it)}" }, t.snr?.let { "snr ${snrGrade(it)}" })
            if (grades.isNotEmpty()) out += stat("  " + grades.joinToString("  "))
        }
        out += spark("cell", history.mapNotNull { h -> h.cellDbm?.let { h.atMillis to it } }, now, CELL_LOW, CELL_HIGH)
        var neighboursShown = false
        towers.forEach { t ->
            if (!t.registered && !neighboursShown && towers.first().registered) {
                out += SignalLine(" neighbours", SignalLine.Kind.DIM)
                neighboursShown = true
            }
            val first = buildString {
                append(if (t.registered) "*" else " ").append(t.tech.padEnd(4))
                t.band?.let { append(" b$it") }
                t.pci?.let { append(" pci$it") }
                t.channel?.let { append(" ch$it") }
            }
            val second = buildString {
                append("  ").append(bars(t.level)).append(' ')
                append(t.dbm?.let { "${it}dBm" } ?: "--dBm")
                t.quality?.let { append(" q$it") }
                t.snr?.let { append(" snr${fmt1(it)}") }
            }
            out += SignalLine(fit(first), if (t.registered) SignalLine.Kind.ACTIVE else SignalLine.Kind.ROW)
            out += SignalLine(fit(second), SignalLine.Kind.DIM, t.level.coerceIn(0, 4))
            if (t.registered && (t.plmn != null || t.cellId != null)) {
                val id = listOfNotNull(t.plmn, t.area?.let { "a$it" }, t.cellId?.let { "id$it" }).joinToString(" ")
                out += SignalLine(fit("  $id"), SignalLine.Kind.DIM)
            }
            if (t.registered) out += towerLines(t)
        }
        out += handoffLines(handoffs, now)
        return out
    }

    /** Sparkline scales: the dBm that draws `_` and the one that draws `#`. */
    const val CELL_LOW = -120
    const val CELL_HIGH = -75
    const val WIFI_LOW = -90
    const val WIFI_HIGH = -35

    private const val SPARK_WIDTH = 16

    /**
     * `  cell _.:-==++**##  -95` over the last 10 minutes, then the range. Nothing until there are readings.
     */
    private fun spark(label: String, values: List<Pair<Long, Int>>, now: Long, low: Int, high: Int): List<SignalLine> {
        val recent = values.filter { it.first in (now - SignalCharts.HISTORY_MS)..now }
        if (recent.isEmpty()) return emptyList()
        val line = SignalCharts.sparkline(recent, now, SPARK_WIDTH, low, high)
        val head = "  ${label.padEnd(4)} "
        val last = recent.maxBy { it.first }.second
        val text = head + line + " " + "$last".padStart(4)
        val spans = SignalCharts.sparkSpans(line, head.length) +
            Span(text.length - "$last".length, text.length, SignalCharts.levelTint(levelFor(label, last)))
        val lo = recent.minOf { it.second }
        val hi = recent.maxOf { it.second }
        return listOf(
            SignalLine(fit(text), SignalLine.Kind.STAT, spans = spans),
            SignalLine(fit("  ${"10m".padEnd(4)} lo $lo hi $hi"), SignalLine.Kind.DIM),
        )
    }

    private fun levelFor(label: String, dbm: Int): Int = if (label == "cell") {
        when {
            dbm >= -85 -> 4
            dbm >= -95 -> 3
            dbm >= -105 -> 2
            dbm >= -115 -> 1
            else -> 0
        }
    } else {
        rssiLevel(dbm)
    }

    /**
     * The serving tower: for LTE the eNodeB (the site) and sector from the
     * cell ID, the band's frequency, and the distance the timing advance gives.
     */
    private fun towerLines(t: CellTower): List<SignalLine> {
        val out = mutableListOf<SignalLine>()
        if (t.tech == "LTE" && t.cellId != null && t.cellId in 0..0xFFFFFFF) {
            out += SignalLine("  tower ${t.cellId shr 8} sector ${t.cellId and 0xFF}", SignalLine.Kind.DIM)
        }
        val parts = listOfNotNull(
            t.band?.let { b -> SignalCharts.bandMhz(t.tech, b)?.let { f -> "${if (t.tech == "NR") "n" else "b"}$b " + if (f.endsWith("G")) "${f}Hz" else "${f}MHz" } },
            t.timingAdvance?.takeIf { it in 0..1282 }?.let { "ta$it ~${distance(it * LTE_TA_METERS)}" },
        )
        if (parts.isNotEmpty()) out += SignalLine(fit("  " + parts.joinToString(" ")), SignalLine.Kind.DIM)
        return out
    }

    /** Metres of distance per LTE timing-advance step. */
    const val LTE_TA_METERS = 78.12

    private fun distance(m: Double): String = if (m < 1000) "${(m / 10).roundToInt() * 10}m" else "${fmt1(m / 1000)}km"

    /** The last few serving-cell changes, newest first. */
    private fun handoffLines(handoffs: List<Handoff>, now: Long): List<SignalLine> {
        if (handoffs.isEmpty()) return emptyList()
        val recent = handoffs.count { now - it.atMillis <= SignalCharts.HISTORY_MS }
        val out = mutableListOf(BLANK, columns(" handoffs ${handoffs.size}  (10m: $recent)"))
        handoffs.sortedByDescending { it.atMillis }.take(MAX_HANDOFFS).forEach { h ->
            val ago = age(((now - h.atMillis) / 1000).coerceAtLeast(0)).removeSuffix(" ago")
            out += SignalLine(fit("  ${ago.padEnd(4)} ${h.from} > ${h.to}"), SignalLine.Kind.ROW)
        }
        return out
    }

    const val MAX_HANDOFFS = 4

    /** LTE/NR RSRP in words, using the usual field-test steps. */
    fun rsrpGrade(dbm: Int): String = when {
        dbm >= -80 -> "great"
        dbm >= -90 -> "good"
        dbm >= -100 -> "fair"
        else -> "poor"
    }

    fun snrGrade(db: Double): String = when {
        db >= 20 -> "great"
        db >= 13 -> "good"
        db >= 0 -> "fair"
        else -> "poor"
    }

    // -- gnss --------------------------------------------------------------

    /** One row of the per-constellation table. */
    data class ConstellationStats(val constellation: Constellation, val used: Int, val seen: Int, val avgCn0: Int, val maxCn0: Int)

    /** Satellites per constellation, most used first, then most seen. */
    fun constellationStats(sats: List<Satellite>): List<ConstellationStats> =
        sats.groupBy { it.constellation }.map { (c, list) ->
            ConstellationStats(c, list.count { it.usedInFix }, list.size, list.map { it.cn0 }.average().roundToInt(), list.maxOf { it.cn0 }.roundToInt())
        }.sortedWith(compareByDescending<ConstellationStats> { it.used }.thenByDescending { it.seen }.thenBy { it.constellation.ordinal })

    private fun statRow(name: String, used: String, seen: String, avg: String, max: String) =
        "  ${name.padEnd(3)} ${used.padStart(4)} ${seen.padStart(4)} ${avg.padStart(3)} ${max.padStart(3)}"

    private fun satRow(mark: Char, sys: String, id: String, band: String, el: String, az: String, snr: String, bar: String) =
        "$mark${sys.padEnd(3)} ${id.padStart(3)} ${band.padEnd(2)} ${el.padStart(3)} ${az.padStart(3)} ${snr.padStart(3)} $bar"

    /** [facing] (the phone's compass) adds a compass ribbon over the sky plot, for lining the phone up with it. */
    fun gnss(
        part: SignalPart<Satellite>,
        fix: GnssFix?,
        ttffMillis: Long? = null,
        units: Units = Units.METRIC,
        facing: Facing? = null,
    ): List<SignalLine> {
        val sats = part.items.sortedWith(compareByDescending<Satellite> { it.usedInFix }.thenByDescending { it.cn0 })
        val used = sats.count { it.usedInFix }
        val out = mutableListOf(header("gnss", if (sats.isEmpty()) "" else "$used/${sats.size}"))
        if (part.problem == null) {
            out += if (fix == null) {
                SignalLine("  no fix yet", SignalLine.Kind.DIM)
            } else {
                val alt = fix.altitudeMeters?.let { " alt ${it.roundToInt()}m" }.orEmpty()
                SignalLine(fit("  fix ±${fix.accuracyMeters.roundToInt()}m$alt ${age(fix.ageSeconds)}"), SignalLine.Kind.ACTIVE)
            }
            fix?.let { motion(it, units) }?.let { out += stat(it) }
            gnssExtras(sats, ttffMillis)?.let { out += it }
        }
        out += empty(part, "no satellites")
        if (part.problem != null || sats.isEmpty()) return out

        facing?.let { out += SignalCharts.skyRibbon(it) }
        out += SignalCharts.skyPlot(sats, facing = facing?.heading)
        out += SignalCharts.skyLegend(sats, WIDTH, withFacing = facing != null)
        out += BLANK

        // Per constellation: how many help the fix, how many are seen, and their C/N0.
        out += columns(statRow("sys", "used", "seen", "avg", "max"))
        constellationStats(sats).forEach { st ->
            out += stat(statRow(st.constellation.short, "${st.used}", "${st.seen}", "${st.avgCn0}", "${st.maxCn0}"))
                .copy(spans = listOf(Span(2, 2 + st.constellation.short.length, st.constellation.tint)))
        }
        out += stat(statRow("all", "$used", "${sats.size}", "${sats.map { it.cn0 }.average().roundToInt()}", "${sats.maxOf { it.cn0 }.roundToInt()}"))
        val bands = sats.mapNotNull { band(it.carrierHz).ifEmpty { null } }.groupingBy { it }.eachCount()
        if (bands.isNotEmpty()) {
            out += stat("  bands " + bands.entries.sortedByDescending { it.value }.joinToString(" ") { "${it.key}:${it.value}" })
        }

        out += BLANK
        out += columns(satRow(' ', "sys", "id", "bd", "el", "az", "snr", ""))
        sats.forEach { sat ->
            // `*GPS  12 L1  45 270  38 ##`
            val bar = cn0Bar(sat.cn0)
            val text = satRow(
                if (sat.usedInFix) '*' else ' ', sat.constellation.short, "${sat.svid}", band(sat.carrierHz),
                "${sat.elevation.roundToInt()}", "${sat.azimuth.roundToInt().mod(360)}", "${sat.cn0.roundToInt()}", bar,
            )
            val kind = when {
                sat.usedInFix -> SignalLine.Kind.ACTIVE
                sat.cn0 < WEAK_CN0 -> SignalLine.Kind.DIM
                else -> SignalLine.Kind.ROW
            }
            // No bar, no colour: a bare level would colour a negative elevation as if it were dBm.
            out += SignalLine(fit(text), kind, bar.length.takeIf { it > 0 }, listOf(Span(1, 4, sat.constellation.tint)))
        }
        return out
    }

    /** `  spd 12mph hdg 270 v±6m`, or null if the fix has none of them. */
    private fun motion(fix: GnssFix, units: Units): String? {
        val parts = listOfNotNull(
            fix.speedMps?.let { "spd " + speed(it, units) },
            fix.bearingDegrees?.takeIf { (fix.speedMps ?: 0.0) >= 0.5 }?.let { "hdg ${it.roundToInt().mod(360)}" },
            fix.verticalAccuracyMeters?.let { "v±${it.roundToInt()}m" },
        )
        return if (parts.isEmpty()) null else "  " + parts.joinToString(" ")
    }

    fun speed(mps: Double, units: Units): String = when (units) {
        Units.IMPERIAL -> "${(mps * 2.23694).roundToInt()}mph"
        Units.METRIC -> "${(mps * 3.6).roundToInt()}km/h"
    }

    /**
     * `  ttff 31.2s  L5 yes (6)`: how long the first fix took, and whether the
     * chip hears a second frequency (L5/E5a), which makes fixes much more
     * accurate near buildings. `L5 ?` when the chip doesn't report frequencies.
     */
    private fun gnssExtras(sats: List<Satellite>, ttffMillis: Long?): SignalLine? {
        val ttff = ttffMillis?.let { "ttff ${fmt1(it / 1000.0)}s" }
        val l5 = when {
            sats.isEmpty() -> null
            sats.none { it.carrierHz != null } -> "L5 ?"
            else -> sats.count { band(it.carrierHz) in DUAL_BANDS }.let { n -> if (n > 0) "L5 yes ($n)" else "L5 no" }
        }
        val parts = listOfNotNull(ttff, l5)
        if (parts.isEmpty()) return null
        val text = "  " + parts.joinToString("  ")
        val spans = if (l5 != null && l5.startsWith("L5 yes")) {
            listOf(Span(text.indexOf("L5"), text.indexOf("L5") + 6, Tint.GREEN))
        } else {
            emptyList()
        }
        return SignalLine(fit(text), SignalLine.Kind.STAT, spans = spans)
    }

    /** Second-frequency bands: what dual-frequency GNSS means on phones. */
    private val DUAL_BANDS = setOf("L5", "E5", "L2")

    /** Below this a satellite is too weak to help a fix. */
    const val WEAK_CN0 = 20.0

    /**
     * A two-letter band from the carrier frequency: `L1` (also Galileo E1 and
     * BeiDou B1), `G1` (GLONASS), `L2`, `G2`, `L5` (also E5a and B2a), `E5`
     * (E5b and B2b), `E6` (also B3), `S`. Blank if the chip does not say.
     */
    fun band(hz: Double?): String {
        if (hz == null || hz <= 0) return ""
        val mhz = hz / 1e6
        return when {
            mhz in 1559.0..1593.0 -> "L1"
            mhz in 1593.0..1610.0 -> "G1"
            mhz in 1215.0..1235.0 -> "L2"
            mhz in 1235.0..1256.0 -> "G2"
            mhz in 1160.0..1192.0 -> "L5"
            mhz in 1192.0..1215.0 -> "E5"
            mhz in 1256.0..1300.0 -> "E6"
            mhz in 2400.0..2600.0 -> "S"
            else -> "?"
        }
    }

    /** One `#` per 10 dB-Hz above 10, up to 4: `38` is `##`, `45` is `###`. */
    fun cn0Bar(cn0: Double): String = "#".repeat(((cn0 - 10) / 10).toInt().coerceIn(0, 4))

    // -- wifi --------------------------------------------------------------

    private const val WIFI_NAME = 15

    /** No bar here: the name gets the room, and the row's colour shows strength. */
    private fun wifiRow(mark: Char, name: String, dbm: String, ch: String, band: String) =
        "$mark${clip(name, WIFI_NAME).padEnd(WIFI_NAME)} ${dbm.padStart(4)} ${ch.padStart(3)} $band"

    fun wifi(part: SignalPart<WifiNetwork>, history: List<SignalSample> = emptyList(), now: Long = 0): List<SignalLine> {
        val nets = part.items.sortedWith(compareByDescending<WifiNetwork> { it.connected }.thenByDescending { it.rssi })
        val out = mutableListOf(header("wifi", if (nets.isEmpty()) "" else "${nets.size}"))
        out += empty(part, "no networks")
        if (part.problem != null || nets.isEmpty()) return out

        // `  2G 5  5G 8  6G 1`, then the most crowded channels.
        val bands = nets.groupingBy { wifiBand(it.frequencyMhz) }.eachCount()
        out += stat("  " + listOf("2G", "5G", "6G", "?").filter { it in bands }.joinToString("  ") { "$it ${bands[it]}" })
        val busy = nets.mapNotNull { wifiChannel(it.frequencyMhz) }.groupingBy { it }.eachCount()
            .entries.filter { it.value > 1 }.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).take(3)
        if (busy.isNotEmpty()) out += stat("  busy " + busy.joinToString(" ") { "ch${it.key}:${it.value}" })
        out += spark("wifi", history.mapNotNull { h -> h.wifiRssi?.let { h.atMillis to it } }, now, WIFI_LOW, WIFI_HIGH)
        out += channelLines(nets)

        out += BLANK
        out += columns(wifiRow(' ', "ssid", "dBm", "ch", "bd"))
        nets.forEach { n ->
            val level = rssiLevel(n.rssi)
            val text = wifiRow(
                if (n.connected) '*' else ' ', n.ssid.ifEmpty { "(hidden)" }, "${n.rssi}",
                "${wifiChannel(n.frequencyMhz) ?: "?"}", wifiBand(n.frequencyMhz),
            )
            val kind = when {
                n.connected -> SignalLine.Kind.ACTIVE
                n.rssi < WEAK_DBM -> SignalLine.Kind.DIM
                else -> SignalLine.Kind.ROW
            }
            out += SignalLine(fit(text), kind, level)
        }
        return out
    }

    /**
     * The channel map: a crowding bar per 2.4 GHz channel, network counts on
     * the 5 GHz channels every router can use, and the quietest choice in each.
     */
    private fun channelLines(nets: List<WifiNetwork>): List<SignalLine> {
        val has24 = nets.any { wifiBand(it.frequencyMhz) == "2G" }
        val has5 = nets.any { wifiBand(it.frequencyMhz) == "5G" }
        if (!has24 && !has5) return emptyList()
        val out = mutableListOf(BLANK, columns(" channels (quiet = green)"))
        if (has24) {
            out += SignalLine("  2.4GHz", SignalLine.Kind.DIM)
            out += SignalCharts.channelMap(nets)
        }
        if (has5) {
            out += SignalLine("  5GHz networks per channel", SignalLine.Kind.DIM)
            out += SignalCharts.channelCounts(nets, "36-48:  ", listOf(36, 40, 44, 48), "5G")
            out += SignalCharts.channelCounts(nets, "149-165:", listOf(149, 153, 157, 161, 165), "5G")
        }
        val best = listOfNotNull(
            if (has24) "2.4G ch${SignalCharts.quietest(nets, SignalCharts.CLEAR_24, "2G")}" else null,
            if (has5) "5G ch${SignalCharts.quietest(nets, SignalCharts.NON_DFS_5, "5G")}" else null,
        )
        val text = "  best: " + best.joinToString("  ")
        out += SignalLine(fit(text), SignalLine.Kind.STAT, spans = listOf(Span(8, text.length, Tint.GREEN)))
        return out
    }

    /** Wi-Fi and Bluetooth rows below this are dimmed. */
    const val WEAK_DBM = -80

    /** The channel number for a Wi-Fi frequency, or null if it is not a Wi-Fi channel. */
    fun wifiChannel(mhz: Int): Int? = when (mhz) {
        2484 -> 14
        in 2412..2472 -> (mhz - 2407) / 5
        in 5160..5885 -> (mhz - 5000) / 5
        in 5955..7115 -> (mhz - 5950) / 5
        else -> null
    }

    fun wifiBand(mhz: Int): String = when (mhz) {
        in 2400..2500 -> "2G"
        in 4900..5900 -> "5G"
        in 5925..7125 -> "6G"
        else -> "?"
    }

    // -- bluetooth ---------------------------------------------------------

    private const val BT_NAME = 17

    private fun btRow(name: String, dbm: String, bar: String) = " ${clip(name, BT_NAME).padEnd(BT_NAME)} ${dbm.padStart(4)} $bar"

    fun bluetooth(part: SignalPart<BtDevice>): List<SignalLine> {
        val devices = part.items.sortedByDescending { it.rssi }
        val out = mutableListOf(header("bt", if (devices.isEmpty()) "" else "${devices.size}"))
        out += empty(part, "no devices")
        if (part.problem != null || devices.isEmpty()) return out

        val named = devices.count { !it.name.isNullOrBlank() }
        out += stat("  named $named  unnamed ${devices.size - named}")
        out += stat("  near ${devices.count { it.rssi >= NEAR_DBM }}  far ${devices.count { it.rssi < WEAK_DBM }}")
        out += columns(btRow("name", "dBm", ""))
        devices.forEach { d ->
            // ` Pixel Buds Pro w~  -52 ####` or ` 4C:..:9A:1F        -90 ....`
            val level = rssiLevel(d.rssi)
            val name = d.name?.ifBlank { null } ?: shortAddress(d.address)
            out += SignalLine(fit(btRow(name, "${d.rssi}", bars(level))), if (d.rssi < WEAK_DBM) SignalLine.Kind.DIM else SignalLine.Kind.ROW, level)
        }
        return out
    }

    /** Bluetooth devices at or above this are counted as near (a few metres). */
    const val NEAR_DBM = -60

    /** `AA:BB:CC:DD:EE:FF` as `AA:..:EE:FF`. */
    fun shortAddress(address: String): String {
        val parts = address.split(':')
        return if (parts.size == 6) "${parts[0]}:..:${parts[4]}:${parts[5]}" else address
    }

    /** 0 to 4 bars for a Wi-Fi or Bluetooth RSSI, in the same steps Android uses for Wi-Fi. */
    fun rssiLevel(dbm: Int): Int = when {
        dbm >= -55 -> 4
        dbm >= -66 -> 3
        dbm >= -77 -> 2
        dbm >= -88 -> 1
        else -> 0
    }

    // -- log ---------------------------------------------------------------

    /**
     * The walk/drive log control, shown under the tabs: a tappable line that
     * starts or stops it, then what it is writing.
     */
    fun logLines(log: LogStatus): List<SignalLine> {
        val out = mutableListOf<SignalLine>()
        if (log.recording) {
            val text = "[rec] ${log.rows} rows  tap to stop"
            out += SignalLine(fit(text), SignalLine.Kind.ACTION, spans = listOf(Span(0, 5, Tint.RED)))
            log.file?.let { out += SignalLine(fit("  file $it"), SignalLine.Kind.DIM) }
        } else {
            out += SignalLine("[log] tap to record a trip", SignalLine.Kind.ACTION, spans = listOf(Span(0, 5, Tint.CYAN)))
            when {
                log.error != null -> out += SignalLine(fit("  ${log.error}"), SignalLine.Kind.PROBLEM)
                log.file != null -> {
                    out += SignalLine(fit("  saved ${log.rows} rows to Download"), SignalLine.Kind.DIM)
                    out += SignalLine(fit("  file ${log.file}"), SignalLine.Kind.DIM)
                }
            }
        }
        return out
    }

    // -- shared ------------------------------------------------------------

    /** `###.` style bars, always 4 wide. */
    fun bars(level: Int): String {
        val n = level.coerceIn(0, 4)
        return "#".repeat(n) + ".".repeat(4 - n)
    }

    private fun age(seconds: Long): String = when {
        seconds < 2 -> "now"
        seconds < 60 -> "${seconds}s ago"
        seconds < 3600 -> "${seconds / 60}m ago"
        else -> "${seconds / 3600}h ago"
    }

    private fun fmt1(d: Double): String {
        val r = (d * 10).roundToInt()
        return if (r % 10 == 0) "${r / 10}" else "${r / 10.0}"
    }

    /** Cuts [s] to [width], marking the cut with `~`. */
    fun clip(s: String, width: Int): String = if (s.length <= width) s else s.take(width - 1).trimEnd() + "~"

    /** Clipped to [WIDTH], with no trailing spaces. */
    private fun fit(s: String) = clip(s.trimEnd(), WIDTH)
}
