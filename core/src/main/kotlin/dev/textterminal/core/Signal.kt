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
)

enum class Constellation(val short: String) {
    GPS("GPS"), GLONASS("GLO"), GALILEO("GAL"), BEIDOU("BDS"), QZSS("QZS"), SBAS("SBS"), IRNSS("NAV"), UNKNOWN("???")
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

/** The latest GNSS fix, if any. */
data class GnssFix(val accuracyMeters: Double, val ageSeconds: Long)

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    /** 20, 40, 80, 160 or 320, or null. */
    val widthMhz: Int? = null,
    val connected: Boolean = false,
)

data class BtDevice(val name: String?, val address: String, val rssi: Int)

/**
 * What one radio section shows: its rows, or why it has none. [problem] is a
 * short line such as "allow location" and is shown instead of rows.
 */
data class SignalPart<T>(val items: List<T> = emptyList(), val problem: String? = null, val scanning: Boolean = false)

data class SignalSnapshot(
    val cells: SignalPart<CellTower> = SignalPart(scanning = true),
    val satellites: SignalPart<Satellite> = SignalPart(scanning = true),
    val fix: GnssFix? = null,
    val wifi: SignalPart<WifiNetwork> = SignalPart(scanning = true),
    val bluetooth: SignalPart<BtDevice> = SignalPart(scanning = true),
)

/** One line of the signal screen. */
data class SignalLine(val text: String, val kind: Kind) {
    enum class Kind {
        HEADER,

        /** The serving cell, a satellite used in the fix, the connected Wi-Fi. */
        ACTIVE,
        ROW,

        /** Second lines and weak signals. */
        DIM,
        PROBLEM,
    }
}

object SignalFormat {
    /** Every line fits the Jelly Star's screen at the signal screen's 12sp font, like `hack`. */
    const val WIDTH = 28

    /** Lines for the chosen [sections], in the order of [SignalSection]. */
    fun lines(s: SignalSnapshot, sections: Set<SignalSection> = SignalSection.entries.toSet()): List<SignalLine> =
        SignalSection.entries.filter { it in sections }.flatMap { section ->
            when (section) {
                SignalSection.CELL -> cell(s.cells)
                SignalSection.GNSS -> gnss(s.satellites, s.fix)
                SignalSection.WIFI -> wifi(s.wifi)
                SignalSection.BLUETOOTH -> bluetooth(s.bluetooth)
            }
        }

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

    // -- cell --------------------------------------------------------------

    fun cell(part: SignalPart<CellTower>): List<SignalLine> {
        val towers = part.items.sortedWith(compareByDescending<CellTower> { it.registered }.thenByDescending { it.dbm ?: Int.MIN_VALUE })
        val out = mutableListOf(header("cell", if (towers.isEmpty()) "" else "${towers.size}"))
        out += empty(part, "no cells heard")
        if (part.problem != null) return out
        towers.forEach { t ->
            val mark = if (t.registered) "*" else " "
            val first = buildString {
                append(mark).append(t.tech.padEnd(4))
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
            out += SignalLine(fit(second), SignalLine.Kind.DIM)
            if (t.registered && (t.plmn != null || t.cellId != null)) {
                val id = listOfNotNull(t.plmn, t.area?.let { "a$it" }, t.cellId?.let { "id$it" }).joinToString(" ")
                out += SignalLine(fit("  $id"), SignalLine.Kind.DIM)
            }
        }
        return out
    }

    // -- gnss --------------------------------------------------------------

    fun gnss(part: SignalPart<Satellite>, fix: GnssFix?): List<SignalLine> {
        val sats = part.items.sortedWith(compareByDescending<Satellite> { it.usedInFix }.thenByDescending { it.cn0 })
        val used = sats.count { it.usedInFix }
        val out = mutableListOf(header("gnss", if (sats.isEmpty()) "" else "$used/${sats.size}"))
        if (part.problem == null) {
            out += SignalLine(
                if (fix == null) "  no fix yet" else fit("  fix ±${fix.accuracyMeters.roundToInt()}m ${age(fix.ageSeconds)}"),
                if (fix == null) SignalLine.Kind.DIM else SignalLine.Kind.ACTIVE,
            )
        }
        out += empty(part, "no satellites")
        if (part.problem != null) return out
        sats.forEach { sat ->
            // `*GPS 12 L1 e45 a270 38 ####`
            val text = buildString {
                append(if (sat.usedInFix) '*' else ' ')
                append(sat.constellation.short).append(' ')
                append(sat.svid.toString().padStart(3)).append(' ')
                append(band(sat.carrierHz).padEnd(2)).append(' ')
                append("e${sat.elevation.roundToInt()}".padEnd(3)).append(' ')
                append("a${sat.azimuth.roundToInt().mod(360)}".padEnd(4)).append(' ')
                append(sat.cn0.roundToInt().toString().padStart(2)).append(' ')
                append(cn0Bar(sat.cn0))
            }
            val kind = when {
                sat.usedInFix -> SignalLine.Kind.ACTIVE
                sat.cn0 < WEAK_CN0 -> SignalLine.Kind.DIM
                else -> SignalLine.Kind.ROW
            }
            out += SignalLine(fit(text), kind)
        }
        return out
    }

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

    fun wifi(part: SignalPart<WifiNetwork>): List<SignalLine> {
        val nets = part.items.sortedWith(compareByDescending<WifiNetwork> { it.connected }.thenByDescending { it.rssi })
        val out = mutableListOf(header("wifi", if (nets.isEmpty()) "" else "${nets.size}"))
        out += empty(part, "no networks")
        if (part.problem != null) return out
        nets.forEach { n ->
            // `*home-net    -54 ch36  5G`
            val name = n.ssid.ifEmpty { "(hidden)" }
            val tail = " ${n.rssi.toString().padStart(4)} ${("ch" + (wifiChannel(n.frequencyMhz) ?: "?")).padEnd(5)} ${wifiBand(n.frequencyMhz)}"
            val nameWidth = WIDTH - 1 - tail.length
            val text = (if (n.connected) "*" else " ") + clip(name, nameWidth).padEnd(nameWidth) + tail
            val kind = when {
                n.connected -> SignalLine.Kind.ACTIVE
                n.rssi < WEAK_DBM -> SignalLine.Kind.DIM
                else -> SignalLine.Kind.ROW
            }
            out += SignalLine(fit(text), kind)
        }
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

    fun bluetooth(part: SignalPart<BtDevice>): List<SignalLine> {
        val devices = part.items.sortedByDescending { it.rssi }
        val out = mutableListOf(header("bt", if (devices.isEmpty()) "" else "${devices.size}"))
        out += empty(part, "no devices")
        if (part.problem != null) return out
        devices.forEach { d ->
            // ` Pixel Buds     -61 ###` or ` 4C:..:9A:1F     -80 #`
            val tail = " ${d.rssi.toString().padStart(4)} ${bars(rssiLevel(d.rssi))}"
            val nameWidth = WIDTH - 1 - tail.length
            val name = d.name?.ifBlank { null } ?: shortAddress(d.address)
            out += SignalLine(fit(" " + clip(name, nameWidth).padEnd(nameWidth) + tail), if (d.rssi < WEAK_DBM) SignalLine.Kind.DIM else SignalLine.Kind.ROW)
        }
        return out
    }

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

    // -- shared ------------------------------------------------------------

    /** `[###.]` style bars, always 4 wide. */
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
