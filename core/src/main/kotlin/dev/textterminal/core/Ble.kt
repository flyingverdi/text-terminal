package dev.textterminal.core

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The BLE Scanner side app (`blescan`): nearby Bluetooth LE devices, who made
 * them, what they advertise, and a tracker detector. The app hands over each
 * device's raw advertising bytes; parsing, identifying and formatting all
 * happen here so they are tested without a phone.
 */

/**
 * One advertisement, parsed from its AD structures. Bytes are kept as
 * unsigned ints (0 to 255). Service UUIDs are 4 hex digits for 16-bit ones
 * (`180F`), 8 for 32-bit, or the full lowercase form for 128-bit.
 */
data class BleAdvert(
    val name: String? = null,
    val flags: Int? = null,
    /** Radiated power at the antenna, in dBm. */
    val txPower: Int? = null,
    val appearance: Int? = null,
    val services: List<String> = emptyList(),
    /** Company id to payload. */
    val manufacturer: Map<Int, List<Int>> = emptyMap(),
    /** Service UUID to payload. */
    val serviceData: Map<String, List<Int>> = emptyMap(),
) {
    companion object {
        /** Parses raw advertising (plus scan response) bytes. Stops quietly at the first malformed structure. */
        fun parse(bytes: ByteArray): BleAdvert {
            var name: String? = null
            var flags: Int? = null
            var tx: Int? = null
            var appearance: Int? = null
            val services = mutableListOf<String>()
            val manufacturer = LinkedHashMap<Int, List<Int>>()
            val serviceData = LinkedHashMap<String, List<Int>>()
            var i = 0
            while (i < bytes.size) {
                val len = bytes[i].toInt() and 0xFF
                if (len == 0 || i + 1 + len > bytes.size) break
                val type = bytes[i + 1].toInt() and 0xFF
                val data = (i + 2 until i + 1 + len).map { bytes[it].toInt() and 0xFF }
                when (type) {
                    0x01 -> flags = data.firstOrNull()
                    0x02, 0x03 -> data.chunked(2).filter { it.size == 2 }.forEach { services += uuid(it) }
                    0x04, 0x05 -> data.chunked(4).filter { it.size == 4 }.forEach { services += uuid(it) }
                    0x06, 0x07 -> data.chunked(16).filter { it.size == 16 }.forEach { services += uuid(it) }
                    0x08 -> if (name == null) name = text(data)
                    0x09 -> name = text(data)
                    0x0A -> tx = data.firstOrNull()?.toByte()?.toInt()
                    0x19 -> if (data.size >= 2) appearance = data[0] or (data[1] shl 8)
                    0x16 -> if (data.size >= 2) serviceData[uuid(data.take(2))] = data.drop(2)
                    0x20 -> if (data.size >= 4) serviceData[uuid(data.take(4))] = data.drop(4)
                    0x21 -> if (data.size >= 16) serviceData[uuid(data.take(16))] = data.drop(16)
                    0xFF -> if (data.size >= 2) manufacturer[data[0] or (data[1] shl 8)] = data.drop(2)
                }
                i += 1 + len
            }
            return BleAdvert(name?.ifBlank { null }, flags, tx, appearance, services.distinct(), manufacturer, serviceData)
        }

        private fun text(data: List<Int>): String =
            ByteArray(data.size) { data[it].toByte() }.decodeToString().trimEnd('\u0000').trim()

        private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

        /** Little-endian UUID bytes as text; 128-bit UUIDs on the Bluetooth base become their short form. */
        fun uuid(le: List<Int>): String {
            val hex = le.reversed().joinToString("") { it.toString(16).padStart(2, '0') }
            return when (le.size) {
                2 -> hex.uppercase()
                4 -> hex.uppercase()
                else -> {
                    val full = "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
                    if (full.startsWith("0000") && full.endsWith(BASE_SUFFIX)) full.substring(4, 8).uppercase() else full
                }
            }
        }
    }
}

/** A device as the scanner has heard it. Times are milliseconds on one clock (elapsed realtime on the phone). */
data class BleDevice(
    val address: String,
    val rssi: Int,
    val advert: BleAdvert = BleAdvert(),
    val connectable: Boolean = true,
    val firstSeenMs: Long = 0,
    val lastSeenMs: Long = 0,
    /** Advertisements heard so far. */
    val heard: Int = 1,
    /** Strongest RSSI heard. */
    val bestRssi: Int = rssi,
)

data class BleSnapshot(
    val devices: List<BleDevice> = emptyList(),
    /** Why nothing is shown, such as "bluetooth is off". */
    val problem: String? = null,
    val scanning: Boolean = true,
    val nowMs: Long = 0,
)

enum class TrackerType(val label: String) {
    FIND_MY("Find My"),
    SMART_TAG("SmartTag"),
    TILE("Tile"),
    FIND_HUB("Find Hub"),

    /** Any tag using the cross-platform unwanted-tracking advert (IETF DULT). */
    DULT("tracker"),
}

/**
 * What a device seems to be. [away] is true when a Find My tag says it is
 * separated from its owner, false when it says its owner is near, and null
 * when the device does not say.
 */
data class BleIdentity(val maker: String?, val kind: String?, val tracker: TrackerType? = null, val away: Boolean? = null)

object BleIdentify {
    /** Bluetooth SIG company ids for makers that turn up often. Names are short to fit the screen. */
    val COMPANIES = mapOf(
        0x0001 to "Nokia",
        0x0002 to "Intel",
        0x0006 to "Microsoft",
        0x000A to "Qualcomm",
        0x000D to "TI",
        0x000F to "Broadcom",
        0x0046 to "MediaTek",
        0x004C to "Apple",
        0x0059 to "Nordic",
        0x006B to "Polar",
        0x0075 to "Samsung",
        0x0087 to "Garmin",
        0x009E to "Bose",
        0x00C4 to "LG",
        0x00E0 to "Google",
        0x012D to "Sony",
        0x0157 to "Huami",
        0x0171 to "Amazon",
        0x027D to "Huawei",
        0x02E5 to "Espressif",
        0x02FF to "SiliconLabs",
        0x038F to "Xiaomi",
        0x0499 to "Ruuvi",
    )

    /** Standard and member 16-bit service UUIDs. */
    val SERVICES = mapOf(
        "1800" to "GAP",
        "1801" to "GATT",
        "1802" to "Alert",
        "1803" to "LinkLoss",
        "1804" to "TxPower",
        "1805" to "Time",
        "1808" to "Glucose",
        "1809" to "Thermometer",
        "180A" to "DeviceInfo",
        "180D" to "HeartRate",
        "180F" to "Battery",
        "1810" to "BloodPress",
        "1812" to "HID",
        "1814" to "Running",
        "1816" to "CyclingSpd",
        "1818" to "CyclingPwr",
        "181A" to "EnvSensing",
        "181C" to "UserData",
        "1826" to "Fitness",
        "1844" to "Volume",
        "184E" to "LEAudio",
        "FCB2" to "UnwantedTrk",
        "FD5A" to "SmartTag",
        "FD6F" to "ExposureNtf",
        "FE2C" to "FastPair",
        "FE9F" to "Google",
        "FEAA" to "Eddystone",
        "FEEC" to "Tile",
        "FEED" to "Tile",
    )

    private val SERVICE_MAKERS = mapOf(
        "FD5A" to "Samsung", "FE2C" to "Google", "FE9F" to "Google", "FEAA" to "Google", "FEEC" to "Tile", "FEED" to "Tile",
    )

    /** Appearance categories (the top 10 bits), for devices that say what they are. */
    private val APPEARANCE = mapOf(
        1 to "phone", 2 to "computer", 3 to "watch", 4 to "clock", 5 to "display", 6 to "remote", 7 to "glasses",
        8 to "tag", 9 to "keyring", 10 to "media", 11 to "scanner", 12 to "thermometer", 13 to "heart rate",
        14 to "blood press", 15 to "HID", 16 to "glucose", 17 to "running", 18 to "cycling",
    )

    private val APPLE_TYPES = mapOf(
        0x05 to "AirDrop", 0x07 to "AirPods", 0x09 to "AirPlay", 0x0C to "Handoff", 0x0F to "Nearby", 0x10 to "Apple dev",
    )

    fun company(id: Int): String = COMPANIES[id] ?: "co ${hex4(id)}"

    fun service(uuid: String): String = SERVICES[uuid] ?: uuid.take(8)

    fun identify(a: BleAdvert): BleIdentity {
        val maker = a.manufacturer.keys.firstOrNull()?.let(::company)
            ?: a.services.firstNotNullOfOrNull { SERVICE_MAKERS[it] }
            ?: a.serviceData.keys.firstNotNullOfOrNull { SERVICE_MAKERS[it] }
        tracker(a)?.let { (type, away) -> return BleIdentity(maker ?: makerOf(type), type.label, type, away) }
        return BleIdentity(maker, kind(a))
    }

    private fun makerOf(type: TrackerType): String? = when (type) {
        TrackerType.FIND_MY -> "Apple"
        TrackerType.SMART_TAG -> "Samsung"
        TrackerType.TILE -> "Tile"
        TrackerType.FIND_HUB -> "Google"
        TrackerType.DULT -> null
    }

    /** Apple's manufacturer data is a list of type, length, value entries. */
    fun appleTypes(payload: List<Int>): List<Pair<Int, List<Int>>> {
        val out = mutableListOf<Pair<Int, List<Int>>>()
        var i = 0
        while (i + 1 < payload.size) {
            val type = payload[i]
            val len = payload[i + 1]
            out += type to payload.subList(i + 2, minOf(payload.size, i + 2 + len))
            i += 2 + len
        }
        return out
    }

    private fun tracker(a: BleAdvert): Pair<TrackerType, Boolean?>? {
        a.manufacturer[0x004C]?.let { apple ->
            // Find My: type 0x12. A tag away from its owner sends its full
            // 25-byte key; next to its owner it sends a 2-byte short form.
            appleTypes(apple).firstOrNull { it.first == 0x12 }?.let { (_, v) -> return TrackerType.FIND_MY to (v.size >= 0x19) }
        }
        val all = a.services + a.serviceData.keys
        if ("FD5A" in all) return TrackerType.SMART_TAG to null
        if ("FEED" in all || "FEEC" in all) return TrackerType.TILE to null
        // Google's Find Hub network: an Eddystone frame of type 0x40 or 0x41.
        a.serviceData["FEAA"]?.firstOrNull()?.let { if (it == 0x40 || it == 0x41) return TrackerType.FIND_HUB to null }
        if ("FCB2" in all) return TrackerType.DULT to null
        return null
    }

    private fun kind(a: BleAdvert): String? {
        a.manufacturer[0x004C]?.let { apple ->
            val first = appleTypes(apple).firstOrNull()
            if (first?.first == 0x02 && first.second.size >= 21) return "iBeacon"
            first?.let { APPLE_TYPES[it.first] }?.let { return it }
        }
        a.manufacturer[0x0006]?.firstOrNull()?.let {
            if (it == 0x03) return "SwiftPair"
            if (it == 0x01) return "Windows"
        }
        a.serviceData["FEAA"]?.firstOrNull()?.let { return eddystoneKind(it) }
        if ("FE2C" in a.services || "FE2C" in a.serviceData) return "FastPair"
        if ("FD6F" in a.services) return "ExposureNtf"
        a.appearance?.let { APPEARANCE[it shr 6] }?.let { return it }
        return a.services.firstNotNullOfOrNull { s -> SERVICES[s]?.takeUnless { s == "1800" || s == "1801" } }
    }

    private fun eddystoneKind(frame: Int) = when (frame) {
        0x00 -> "Eddy UID"
        0x10 -> "Eddy URL"
        0x20 -> "Eddy TLM"
        0x30 -> "Eddy EID"
        else -> "Eddystone"
    }

    private val URL_SCHEMES = listOf("http://www.", "https://www.", "http://", "https://")
    private val URL_ENDINGS = listOf(
        ".com/", ".org/", ".edu/", ".net/", ".info/", ".biz/", ".gov/", ".com", ".org", ".edu", ".net", ".info", ".biz", ".gov",
    )

    /** The link in an Eddystone-URL frame, or null. */
    fun eddystoneUrl(a: BleAdvert): String? {
        val d = a.serviceData["FEAA"] ?: return null
        if (d.size < 3 || d[0] != 0x10) return null
        val scheme = URL_SCHEMES.getOrNull(d[2]) ?: return null
        return scheme + d.drop(3).joinToString("") { b -> URL_ENDINGS.getOrNull(b) ?: b.toChar().toString() }
    }

    /** iBeacon fields: UUID, major, minor and the measured power at 1 m. */
    data class IBeacon(val uuid: String, val major: Int, val minor: Int, val power: Int)

    fun iBeacon(a: BleAdvert): IBeacon? {
        val v = a.manufacturer[0x004C] ?: return null
        if (v.size < 23 || v[0] != 0x02 || v[1] != 0x15) return null
        val hex = v.subList(2, 18).joinToString("") { it.toString(16).padStart(2, '0') }
        val uuid = "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
        return IBeacon(uuid, (v[18] shl 8) or v[19], (v[20] shl 8) or v[21], v[22].toByte().toInt())
    }

    /**
     * A rough distance in metres from RSSI, or null without a reference
     * power. iBeacons give the power at 1 m; the Tx Power field is at the
     * antenna, about 41 dB above 1 m at 2.4 GHz. Free-space path loss.
     */
    fun distanceMeters(d: BleDevice): Double? {
        val atOneMeter = iBeacon(d.advert)?.power ?: d.advert.txPower?.let { it - 41 } ?: return null
        return 10.0.pow((atOneMeter - d.rssi) / 20.0)
    }

    fun hex4(id: Int) = id.toString(16).uppercase().padStart(4, '0')
}

/** One line of the BLE screen. Tapping a line with an [address] opens that device. */
data class BleLine(val text: String, val kind: Kind, val level: Int? = null, val address: String? = null) {
    enum class Kind { HEADER, COLUMNS, STAT, ROW, DIM, TRACKER, WARN, PROBLEM, BACK }
}

object BleFormat {
    const val WIDTH = SignalFormat.WIDTH

    /** A tracker heard this long without a break, and not next to its owner, gets a warning. */
    const val FOLLOW_MS = 10 * 60_000L

    private const val NAME = 17

    fun header(title: String, detail: String = ""): BleLine {
        val head = "-- $title${if (detail.isEmpty()) "" else " $detail"} "
        return BleLine(head.padEnd(WIDTH, '-').take(WIDTH), BleLine.Kind.HEADER)
    }

    private fun fit(s: String) = SignalFormat.clip(s.trimEnd(), WIDTH)
    private fun line(text: String, kind: BleLine.Kind, level: Int? = null, address: String? = null) = BleLine(fit(text), kind, level, address)
    private fun row(mark: Char, name: String, dbm: String, bar: String) = "$mark${SignalFormat.clip(name, NAME).padEnd(NAME)} ${dbm.padStart(4)} $bar"

    fun displayName(d: BleDevice): String = d.advert.name ?: SignalFormat.shortAddress(d.address)

    /** `14m`, `2h5m`, `40s`. */
    fun span(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m"
            else -> "${s / 3600}h${(s % 3600 / 60).takeIf { it > 0 }?.let { "${it}m" } ?: ""}"
        }
    }

    private fun meters(m: Double): String = when {
        m < 10 -> "~${(m * 10).roundToInt() / 10.0}m"
        else -> "~${m.roundToInt()}m"
    }

    fun following(d: BleDevice, id: BleIdentity, now: Long): Boolean =
        id.tracker != null && id.away != false && now - d.firstSeenMs >= FOLLOW_MS

    /** The device list, or only trackers when [trackersOnly]. */
    fun list(s: BleSnapshot, trackersOnly: Boolean = false): List<BleLine> {
        val devices = s.devices.sortedByDescending { it.rssi }
        val ids = devices.associate { it.address to BleIdentify.identify(it.advert) }
        val trackers = devices.filter { ids.getValue(it.address).tracker != null }
        val out = mutableListOf<BleLine>()

        if (s.problem != null) {
            out += header("ble")
            out += line("  ${s.problem}", BleLine.Kind.PROBLEM)
            return out
        }

        if (!trackersOnly) {
            out += header("ble", if (devices.isEmpty()) "" else "${devices.size}")
            if (devices.isEmpty()) {
                out += line(if (s.scanning) "  scanning..." else "  no devices", BleLine.Kind.DIM)
                return out
            }
            val named = devices.count { it.advert.name != null }
            out += line("  near ${devices.count { it.rssi >= SignalFormat.NEAR_DBM }}  named $named  trk ${trackers.size}", BleLine.Kind.STAT)
            val makers = devices.mapNotNull { ids.getValue(it.address).maker }.groupingBy { it }.eachCount()
                .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(3)
            if (makers.isNotEmpty()) out += line("  " + makers.joinToString("  ") { "${it.key} ${it.value}" }, BleLine.Kind.STAT)
            out += BleLine("", BleLine.Kind.DIM)
        }

        if (trackers.isNotEmpty() || trackersOnly) {
            out += header("trackers", if (trackers.isEmpty()) "" else "${trackers.size}")
            if (trackers.isEmpty()) {
                out += line(if (s.scanning) "  none heard yet" else "  none heard", BleLine.Kind.DIM)
                out += line("  keep this open to watch", BleLine.Kind.DIM)
            }
            trackers.forEach { d ->
                val id = ids.getValue(d.address)
                val follow = following(d, id, s.nowMs)
                val label = id.tracker!!.label + when (id.away) {
                    true -> " away"
                    false -> " home"
                    null -> ""
                }
                val level = SignalFormat.rssiLevel(d.rssi)
                out += line(row(if (follow) '!' else ' ', label, "${d.rssi}", SignalFormat.bars(level)), BleLine.Kind.TRACKER, level, d.address)
                val dist = BleIdentify.distanceMeters(d)?.let { "  " + meters(it) } ?: ""
                out += line("   with you ${span(s.nowMs - d.firstSeenMs)}$dist  ${SignalFormat.shortAddress(d.address)}", BleLine.Kind.DIM, address = d.address)
                if (follow) out += line("! with you ${span(s.nowMs - d.firstSeenMs)}. yours?", BleLine.Kind.WARN, address = d.address)
            }
            if (trackersOnly) return out
            out += BleLine("", BleLine.Kind.DIM)
        }

        out += header("devices")
        out += line(row(' ', "name", "dBm", ""), BleLine.Kind.COLUMNS)
        devices.forEach { d ->
            val id = ids.getValue(d.address)
            val level = SignalFormat.rssiLevel(d.rssi)
            val kind = if (d.rssi < SignalFormat.WEAK_DBM) BleLine.Kind.DIM else BleLine.Kind.ROW
            out += line(row(' ', displayName(d), "${d.rssi}", SignalFormat.bars(level)), kind, level, d.address)
            out += line("   " + summary(d, id), BleLine.Kind.DIM, address = d.address)
        }
        return out
    }

    /** `Google FastPair Battery+1`: maker, kind, then services not already named. */
    fun summary(d: BleDevice, id: BleIdentity): String {
        val names = d.advert.services.filter { it != "1800" && it != "1801" }.map(BleIdentify::service).distinct()
            .filter { it != id.kind && it != id.maker }
        val shown = names.take(2)
        val more = if (names.size > shown.size) "+${names.size - shown.size}" else ""
        val parts = listOfNotNull(id.maker, id.kind) + shown
        return (parts.joinToString(" ") + more).ifEmpty { if (d.connectable) "connectable" else "beacon" }
    }

    /** Everything about one device, for when it is tapped. */
    fun detail(d: BleDevice, now: Long): List<BleLine> {
        val a = d.advert
        val id = BleIdentify.identify(a)
        val level = SignalFormat.rssiLevel(d.rssi)
        val out = mutableListOf(
            line("< back", BleLine.Kind.BACK),
            header(SignalFormat.clip(displayName(d), WIDTH - 4)),
            line(" addr  ${d.address}", BleLine.Kind.ROW),
        )
        id.maker?.let { out += line(" maker $it", BleLine.Kind.ROW) }
        id.kind?.let { out += line(" kind  $it", BleLine.Kind.ROW) }
        out += line(" rssi  ${d.rssi}  best ${d.bestRssi}  ${SignalFormat.bars(level)}", BleLine.Kind.ROW, level)
        val dist = BleIdentify.distanceMeters(d)?.let { "  " + meters(it) } ?: ""
        when {
            a.txPower != null -> out += line(" tx    ${a.txPower}dBm$dist", BleLine.Kind.ROW)
            dist.isNotEmpty() -> out += line(" dist $dist", BleLine.Kind.ROW)
        }
        val seen = now - d.firstSeenMs
        val rate = if (seen >= 1000) "  ${fmtRate(d.heard * 1000.0 / seen)}/s" else ""
        out += line(" seen  ${span(seen)}  ads ${d.heard}$rate", BleLine.Kind.ROW)
        out += line(" conn  ${if (d.connectable) "yes" else "no"}", BleLine.Kind.ROW)

        if (id.tracker != null) {
            out += line(" track ${id.tracker.label}" + when (id.away) {
                true -> " (owner away)"
                false -> " (owner near)"
                null -> ""
            }, BleLine.Kind.TRACKER)
            if (following(d, id, now)) out += line("! with you ${span(seen)}. yours?", BleLine.Kind.WARN)
        }
        BleIdentify.iBeacon(a)?.let { b ->
            out += header("ibeacon")
            out += line("  ${b.uuid.take(18)}", BleLine.Kind.ROW)
            out += line("  ${b.uuid.drop(18)}", BleLine.Kind.ROW)
            out += line("  major ${b.major} minor ${b.minor}", BleLine.Kind.ROW)
        }
        BleIdentify.eddystoneUrl(a)?.let { url ->
            out += header("url")
            url.chunked(WIDTH - 2).forEach { out += line("  $it", BleLine.Kind.ROW) }
        }
        if (a.services.isNotEmpty()) {
            out += header("services", "${a.services.size}")
            a.services.forEach { u ->
                val known = BleIdentify.SERVICES[u]
                out += if (u.length > 8) {
                    listOf(line("  ${u.take(18)}", BleLine.Kind.ROW), line("    ${u.drop(18)}", BleLine.Kind.DIM))
                } else {
                    listOf(line("  ${u.padEnd(4)} ${known ?: ""}", BleLine.Kind.ROW))
                }
            }
        }
        a.manufacturer.forEach { (company, bytes) ->
            out += header("maker data")
            out += line("  ${BleIdentify.hex4(company)} ${BleIdentify.company(company)}  ${bytes.size}B", BleLine.Kind.ROW)
            out += hexLines(bytes)
        }
        a.serviceData.forEach { (u, bytes) ->
            out += header("svc data")
            out += line("  ${if (u.length > 8) u.take(18) else u} ${BleIdentify.SERVICES[u] ?: ""}  ${bytes.size}B", BleLine.Kind.ROW)
            out += hexLines(bytes)
        }
        a.flags?.let { out += line(" flags ${it.toString(16).padStart(2, '0')}", BleLine.Kind.DIM) }
        a.appearance?.let { out += line(" appearance ${BleIdentify.hex4(it)}", BleLine.Kind.DIM) }
        return out
    }

    /** 8 bytes per line: `  12 19 10 ab cd ef 01 02`. */
    fun hexLines(bytes: List<Int>): List<BleLine> =
        bytes.chunked(8).map { chunk -> line("  " + chunk.joinToString(" ") { it.toString(16).padStart(2, '0') }, BleLine.Kind.DIM) }

    private fun fmtRate(r: Double): String = if (r >= 10) "${r.roundToInt()}" else "${(r * 10).roundToInt() / 10.0}"
}
