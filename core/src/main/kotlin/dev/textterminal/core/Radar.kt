package dev.textterminal.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The parts of Flight Radar: the map, the list of aircraft, or both. */
enum class RadarView(val title: String, val names: List<String>) {
    MAP("map", listOf("map", "scope", "plot")),
    LIST("list", listOf("list", "ls", "table")),
    ;

    companion object {
        fun named(word: String): RadarView? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/**
 * One aircraft as an ADS-B feed reports it. [seenPosSec] is how old the
 * position was when the feed answered; [altFt] is barometric altitude, null
 * when it isn't known or the aircraft is [onGround].
 */
data class Aircraft(
    val hex: String,
    val lat: Double,
    val lon: Double,
    val callsign: String? = null,
    val registration: String? = null,
    val type: String? = null,
    val description: String? = null,
    val altFt: Int? = null,
    val onGround: Boolean = false,
    val speedKt: Double? = null,
    val track: Double? = null,
    val vertRateFpm: Int? = null,
    val squawk: String? = null,
    val emergency: String? = null,
    val category: String? = null,
    val seenPosSec: Double = 0.0,
) {
    /** What to call it: the flight's callsign, else its registration, else its ICAO address. */
    val name: String get() = callsign ?: registration ?: hex.uppercase()

    /** A distress squawk or an emergency the crew declared, in plain words; null if none. */
    val alert: String?
        get() = when {
            squawk == "7500" -> "hijack (7500)"
            squawk == "7600" -> "radio failure (7600)"
            squawk == "7700" -> "emergency (7700)"
            emergency != null && emergency != "none" -> "emergency: $emergency"
            else -> null
        }

    /**
     * Where it will be [seconds] later if it keeps its speed and track, so
     * the map moves smoothly between feed updates. Aircraft on the ground,
     * or without speed and track, stay put. Capped at 30 s of guessing.
     */
    fun movedOn(seconds: Double): Aircraft {
        val gs = speedKt ?: return this
        val trk = track ?: return this
        if (onGround || seconds <= 0) return this
        val nm = gs * seconds.coerceAtMost(MAX_GUESS_SEC) / 3600
        val (lat2, lon2) = Geo.destination(lat, lon, trk, nm)
        return copy(lat = lat2, lon = lon2)
    }

    companion object {
        const val MAX_GUESS_SEC = 30.0
    }
}

/**
 * Which way the top of the phone points, in degrees from true north, from
 * its compass. [unsure] when Android says the compass needs calibrating.
 */
data class Facing(val heading: Double, val unsure: Boolean = false)

/** Where the phone is, for the middle of the radar. */
data class RadarPlace(val latitude: Double, val longitude: Double, val accuracyMeters: Double? = null)

/**
 * Everything Flight Radar shows: the phone's place, the aircraft from the
 * last good feed answer, when that came (elapsed ms) and from which feed,
 * and why there is no place or no feed when there isn't.
 */
data class RadarInput(
    val place: RadarPlace? = null,
    val placeProblem: String? = null,
    val aircraft: List<Aircraft> = emptyList(),
    val fetchedAtMs: Long? = null,
    val source: String? = null,
    val feedProblem: String? = null,
)

/** One line of the radar screen. A line with [hex] is an aircraft's row: a tap opens its details. */
data class RadarLine(
    val text: String,
    val kind: Kind,
    val hex: String? = null,
    val spans: List<Span> = emptyList(),
) {
    enum class Kind {
        HEADER,

        /** Column names above a table. */
        COLUMNS,

        /** The headline figures. */
        STAT,
        ROW,

        /** An aircraft squawking or declaring an emergency. */
        ALERT,

        /** The map, notes and spacing. */
        DIM,

        /** Tappable: asks for location again. */
        PROBLEM,
    }
}

/** Great-circle sums on a spherical Earth, in nautical miles. */
object Geo {
    private const val EARTH_NM = 3440.065

    fun distanceNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_NM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from the first point to the second, 0 to 360, clockwise from north. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** The point [nm] away from a start along [bearing]. */
    fun destination(lat: Double, lon: Double, bearing: Double, nm: Double): Pair<Double, Double> {
        val d = nm / EARTH_NM
        val b = Math.toRadians(bearing)
        val p1 = Math.toRadians(lat)
        val l1 = Math.toRadians(lon)
        val p2 = asin(sin(p1) * cos(d) + cos(p1) * sin(d) * cos(b))
        val l2 = l1 + atan2(sin(b) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return Math.toDegrees(p2) to ((Math.toDegrees(l2) + 540) % 360 - 180)
    }

    private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** `NE` for 45 degrees: the nearest of the eight compass points. */
    fun compass(bearing: Double): String = POINTS[(((bearing % 360 + 360) % 360) / 45).roundToInt() % 8]
}

/**
 * The free, keyless ADS-B feeds Flight Radar asks: adsb.lol first, then
 * airplanes.live if that fails. Both answer the same readsb JSON for a
 * circle around a point.
 */
object AdsbFeed {
    data class Source(val name: String, val baseUrl: String)

    val SOURCES = listOf(
        Source("adsb.lol", "https://api.adsb.lol/v2/point"),
        Source("airplanes.live", "https://api.airplanes.live/v2/point"),
    )

    /** The feeds won't answer for more than 250 nm. */
    const val MAX_RADIUS_NM = 250

    fun url(source: Source, lat: Double, lon: Double, radiusNm: Int): String =
        "%s/%.4f/%.4f/%d".format(Locale.US, source.baseUrl, lat, lon, radiusNm.coerceIn(1, MAX_RADIUS_NM))

    /** Positions older than this are dropped: the aircraft has probably gone. */
    const val STALE_SEC = 60.0

    /**
     * The aircraft in a feed answer that have a recent position. Throws
     * [IllegalArgumentException] if [json] isn't a feed answer at all.
     */
    fun parse(json: String): List<Aircraft> {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw IllegalArgumentException("not a feed answer", e)
        }
        val list = root.optJSONArray("ac") ?: root.optJSONArray("aircraft")
            ?: if (root.has("ac") || root.has("total") || root.has("now")) JSONArray() else throw IllegalArgumentException("no aircraft list")
        return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::aircraft) }
    }

    private fun aircraft(o: JSONObject): Aircraft? {
        val hex = o.optString("hex").trim().removePrefix("~").ifEmpty { return null }
        var lat = o.optDoubleOrNull("lat")
        var lon = o.optDoubleOrNull("lon")
        var seen = o.optDoubleOrNull("seen_pos") ?: o.optDoubleOrNull("seen") ?: 0.0
        if (lat == null || lon == null) {
            val last = o.optJSONObject("lastPosition") ?: return null
            lat = last.optDoubleOrNull("lat") ?: return null
            lon = last.optDoubleOrNull("lon") ?: return null
            seen = last.optDoubleOrNull("seen_pos") ?: return null
        }
        if (seen > STALE_SEC) return null
        val altRaw = o.opt("alt_baro")
        val ground = altRaw is String && altRaw.equals("ground", ignoreCase = true)
        val alt = if (ground) null else (altRaw as? Number)?.toInt() ?: o.optIntOrNull("alt_geom")
        return Aircraft(
            hex = hex.lowercase(),
            lat = lat,
            lon = lon,
            callsign = o.optText("flight"),
            registration = o.optText("r"),
            type = o.optText("t"),
            description = o.optText("desc"),
            altFt = alt,
            onGround = ground,
            speedKt = o.optDoubleOrNull("gs"),
            track = o.optDoubleOrNull("track") ?: o.optDoubleOrNull("true_heading") ?: o.optDoubleOrNull("mag_heading"),
            vertRateFpm = o.optIntOrNull("baro_rate") ?: o.optIntOrNull("geom_rate"),
            squawk = o.optText("squawk"),
            emergency = o.optText("emergency"),
            category = o.optText("category"),
            seenPosSec = seen,
        )
    }

    private fun JSONObject.optText(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

    private fun JSONObject.optDoubleOrNull(key: String): Double? =
        if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toDouble()?.takeUnless { it.isNaN() }

    private fun JSONObject.optIntOrNull(key: String): Int? = optDoubleOrNull(key)?.roundToInt()
}

/** An aircraft placed relative to the phone, with the map/list label it got. */
data class Contact(val aircraft: Aircraft, val distanceNm: Double, val bearing: Double, val label: Char?)

/** The radar screen as lines of text [WIDTH] characters wide. */
object RadarFormat {
    /** Same width as Signal Viewer and Sky and Time. */
    const val WIDTH = 28

    /** Ranges the range button steps through, in nautical miles. */
    val RANGES = listOf(5, 10, 25, 50, 100, 250)
    const val DEFAULT_RANGE = 25

    /** The next range up from [nm], back to the smallest after the largest. */
    fun nextRange(nm: Int): Int = RANGES.firstOrNull { it > nm } ?: RANGES.first()

    /** Map half-width and half-height in characters. A text cell is about twice as tall as wide. */
    const val MAP_RX = 13
    const val MAP_RY = 6

    /** Labels on the map and in the list, nearest aircraft first. */
    private const val LABELS = "123456789abcdefghijklmnopqrstuvwxyz"

    private val BLANK = RadarLine("", RadarLine.Kind.DIM)

    /**
     * Aircraft within [rangeNm] of [place], nearest first, each moved on by
     * the time since the feed answered ([ageSec]) and labelled.
     */
    fun contacts(place: RadarPlace, aircraft: List<Aircraft>, rangeNm: Int, ageSec: Double = 0.0): List<Contact> =
        aircraft.map { it.movedOn(ageSec + it.seenPosSec) }
            .map { a ->
                val d = Geo.distanceNm(place.latitude, place.longitude, a.lat, a.lon)
                Contact(a, d, Geo.bearing(place.latitude, place.longitude, a.lat, a.lon), null)
            }
            .filter { it.distanceNm <= rangeNm }
            .sortedBy { it.distanceNm }
            .mapIndexed { i, c -> c.copy(label = LABELS.getOrNull(i)) }

    fun lines(
        input: RadarInput,
        rangeNm: Int,
        nowMs: Long,
        views: Set<RadarView> = RadarView.entries.toSet(),
        expanded: Set<String> = emptySet(),
        facing: Facing? = null,
    ): List<RadarLine> {
        val out = mutableListOf<RadarLine>()
        val place = input.place
        if (place == null) {
            out += input.placeProblem?.let { RadarLine(" $it", RadarLine.Kind.PROBLEM) }
                ?: RadarLine(" finding location...", RadarLine.Kind.DIM)
            return out
        }
        val age = input.fetchedAtMs?.let { ((nowMs - it) / 1000.0).coerceAtLeast(0.0) } ?: 0.0
        val contacts = contacts(place, input.aircraft, rangeNm, age)
        out += status(input, contacts, rangeNm, age)
        contacts.filter { it.aircraft.alert != null }.forEach {
            out += RadarLine(fit(" ! ${it.aircraft.name} ${it.aircraft.alert}"), RadarLine.Kind.ALERT, hex = it.aircraft.hex)
        }
        if (RadarView.MAP in views) {
            out += BLANK
            out += header("map ${rangeNm}nm")
            facing?.let { out += ribbon(it) }
            out += map(contacts, rangeNm, facing?.heading)
            out += legend(rangeNm, facing != null)
        }
        if (RadarView.LIST in views) {
            out += BLANK
            out += header("aircraft")
            out += list(contacts, expanded, input.fetchedAtMs == null)
        }
        return out
    }

    /** `-- map 25nm ----------------` filling [WIDTH]. */
    fun header(title: String): RadarLine = RadarLine("-- $title ".padEnd(WIDTH, '-'), RadarLine.Kind.HEADER)

    private fun status(input: RadarInput, contacts: List<Contact>, rangeNm: Int, ageSec: Double): List<RadarLine> {
        val out = mutableListOf<RadarLine>()
        if (input.fetchedAtMs == null) {
            out += input.feedProblem?.let { RadarLine(fit(" $it"), RadarLine.Kind.DIM, spans = listOf(Span(1, it.length + 1, Tint.ORANGE))) }
                ?: RadarLine(" asking the feed...", RadarLine.Kind.DIM)
            return out
        }
        val n = contacts.size
        out += RadarLine(fit(" $n aircraft within ${rangeNm}nm"), RadarLine.Kind.STAT)
        val upd = " upd ${ageText(ageSec)} ago" + (input.source?.let { " via $it" } ?: "")
        out += if (input.feedProblem != null) {
            val note = " ${input.feedProblem}, upd ${ageText(ageSec)}"
            RadarLine(fit(note), RadarLine.Kind.DIM, spans = listOf(Span(1, minOf(note.length, WIDTH), Tint.ORANGE)))
        } else {
            RadarLine(fit(upd), RadarLine.Kind.DIM)
        }
        if (n == 0) return out
        val near = contacts.first()
        out += RadarLine(fit(" near  ${near.aircraft.name.padEnd(8)} ${dist(near.distanceNm)}nm ${Geo.compass(near.bearing)}"), RadarLine.Kind.ROW)
        contacts.filter { it.aircraft.altFt != null }.maxByOrNull { it.aircraft.altFt!! }?.let {
            out += RadarLine(fit(" high  ${it.aircraft.name.padEnd(8)} ${it.aircraft.altFt} ft"), RadarLine.Kind.ROW)
        }
        contacts.filter { it.aircraft.speedKt != null && !it.aircraft.onGround }.maxByOrNull { it.aircraft.speedKt!! }?.let {
            out += RadarLine(fit(" fast  ${it.aircraft.name.padEnd(8)} ${it.aircraft.speedKt!!.roundToInt()} kt"), RadarLine.Kind.ROW)
        }
        return out
    }

    /** `4s`, `2m`. */
    fun ageText(sec: Double): String = if (sec < 60) "${sec.toInt()}s" else "${(sec / 60).toInt()}m"

    /** Altitude in a 4-wide cell: `gnd`, `850`, `8.2k`, `35k`, or `--`. */
    fun altText(a: Aircraft): String = when {
        a.onGround -> "gnd"
        a.altFt == null -> "--"
        a.altFt < 1000 -> "${a.altFt.coerceAtLeast(0)}"
        a.altFt < 10_000 -> "%.1fk".format(Locale.US, a.altFt / 1000.0)
        else -> "${(a.altFt / 1000.0).roundToInt()}k"
    }

    /** `^` climbing, `v` descending, a space when level or unknown. */
    fun climbText(a: Aircraft): String = when {
        a.onGround || a.vertRateFpm == null -> " "
        a.vertRateFpm >= 300 -> "^"
        a.vertRateFpm <= -300 -> "v"
        else -> " "
    }

    /** Colour by height, so the map shows who's low: grey on the ground, then green, yellow, cyan. */
    fun altTint(a: Aircraft): Tint = when {
        a.alert != null -> Tint.RED
        a.onGround -> Tint.DIM
        a.altFt == null -> Tint.BRIGHT
        a.altFt < 10_000 -> Tint.GREEN
        a.altFt < 25_000 -> Tint.YELLOW
        else -> Tint.CYAN
    }

    private fun dist(nm: Double): String =
        if (nm < 10) "%.1f".format(Locale.US, nm) else "${nm.roundToInt()}"

    /**
     * The sky around the phone from above: north up, east right, the phone
     * as `+` in the middle, a dotted ring at the range and one at half of it.
     * Each aircraft is its label, coloured by height; the nearer one wins a
     * shared spot.
     */
    fun map(contacts: List<Contact>, rangeNm: Int, facing: Double? = null): List<RadarLine> {
        val h = MAP_RY * 2 + 1
        val w = MAP_RX * 2 + 1
        val grid = Array(h) { CharArray(w) { ' ' } }
        val tints = Array(h) { arrayOfNulls<Tint>(w) }
        for (deg in 0 until 360 step 4) {
            val (x, y) = place(1.0, deg.toDouble())
            grid[y][x] = '.'
        }
        for (deg in 0 until 360 step 12) {
            val (x, y) = place(0.5, deg.toDouble())
            grid[y][x] = '.'
        }
        grid[MAP_RY][MAP_RX] = '+'
        tints[MAP_RY][MAP_RX] = Tint.BRIGHT
        grid[0][MAP_RX] = 'N'
        tints[0][MAP_RX] = Tint.BRIGHT
        // Where the phone points, on the outer ring, under any aircraft.
        facing?.let {
            val (x, y) = place(1.0, it)
            grid[y][x] = '*'
            tints[y][x] = Tint.MAGENTA
        }
        contacts.filter { it.label != null }.asReversed().forEach { c ->
            val (x, y) = place(c.distanceNm / rangeNm, c.bearing)
            grid[y][x] = c.label!!
            tints[y][x] = altTint(c.aircraft)
        }
        val pad = " "
        return grid.mapIndexed { row, chars ->
            val text = (pad + String(chars)).trimEnd()
            val spans = chars.indices.mapNotNull { col ->
                tints[row][col]?.let { Span(pad.length + col, pad.length + col + 1, it) }
            }.filter { it.end <= text.length }
            RadarLine(text, RadarLine.Kind.DIM, spans = spans)
        }
    }

    /** Degrees per character on the compass ribbon. */
    const val RIBBON_STEP = 5

    private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /**
     * A strip of compass lined up with the map, centred on where the phone
     * points: `.` every 15 degrees, the eight compass points, N in red, and
     * a `^` under the middle with the heading. When north is off the strip,
     * `<N` or `N>` at the end says which way to turn.
     */
    fun ribbon(facing: Facing): List<RadarLine> {
        val w = MAP_RX * 2 + 1
        val chars = CharArray(w) { ' ' }
        val tints = arrayOfNulls<Tint>(w)
        val h = (facing.heading % 360 + 360) % 360
        for (col in 0 until w) {
            val deg = h + (col - MAP_RX) * RIBBON_STEP
            val off = ((deg % 15) + 15) % 15
            if (off < RIBBON_STEP / 2.0 || off >= 15 - RIBBON_STEP / 2.0) chars[col] = '.'
        }
        var northShown = false
        // North last, so it wins a crowded spot.
        (POINTS.indices.drop(1) + 0).forEach { i ->
            val label = POINTS[i]
            val offset = ((i * 45 - h + 540) % 360) - 180
            val col = MAP_RX + (offset / RIBBON_STEP).roundToInt()
            if (col < 0 || col + label.length > w) return@forEach
            label.forEachIndexed { k, ch ->
                chars[col + k] = ch
                tints[col + k] = if (i == 0) Tint.RED else Tint.BRIGHT
            }
            if (i == 0) northShown = true
        }
        if (!northShown) {
            val left = ((h + 360) % 360) < 180 // north is to the left when facing east-ish
            val (at, text) = if (left) 0 to "<N" else (w - 2) to "N>"
            text.forEachIndexed { k, ch ->
                chars[at + k] = ch
                tints[at + k] = Tint.RED
            }
        }
        val pad = " "
        val strip = pad + String(chars)
        val spans = tints.indices.mapNotNull { col -> tints[col]?.let { Span(pad.length + col, pad.length + col + 1, it) } }
        val pointer = pad + " ".repeat(MAP_RX) + "^ %03d %s".format(Locale.US, h.roundToInt() % 360, Geo.compass(h))
        val out = mutableListOf(
            RadarLine(strip.trimEnd(), RadarLine.Kind.DIM, spans = spans.filter { it.end <= strip.trimEnd().length }),
            RadarLine(pointer, RadarLine.Kind.STAT, spans = listOf(Span(pad.length + MAP_RX, pad.length + MAP_RX + 1, Tint.MAGENTA))),
        )
        if (facing.unsure) out += RadarLine(" compass unsure: wave in 8s", RadarLine.Kind.DIM, spans = listOf(Span(1, 27, Tint.ORANGE)))
        return out
    }

    /** Grid column and row for a fraction of the range and a bearing. */
    private fun place(fraction: Double, bearing: Double): Pair<Int, Int> {
        val r = fraction.coerceIn(0.0, 1.0)
        val a = Math.toRadians(bearing)
        val x = (MAP_RX + r * MAP_RX * sin(a)).roundToInt().coerceIn(0, MAP_RX * 2)
        val y = (MAP_RY - r * MAP_RY * cos(a)).roundToInt().coerceIn(0, MAP_RY * 2)
        return x to y
    }

    private fun legend(rangeNm: Int, withFacing: Boolean): List<RadarLine> {
        val half = if (rangeNm % 2 == 0) "${rangeNm / 2}" else "%.1f".format(Locale.US, rangeNm / 2.0)
        val keys = listOf("gnd" to Tint.DIM, "<10k" to Tint.GREEN, "<25k" to Tint.YELLOW, "25k+" to Tint.CYAN)
        var text = ""
        val spans = mutableListOf<Span>()
        keys.forEach { (word, tint) ->
            text += " "
            spans += Span(text.length, text.length + word.length, tint)
            text += word
        }
        if (withFacing) {
            text += " "
            spans += Span(text.length, text.length + 1, Tint.MAGENTA)
            text += "*face"
        }
        return listOf(
            RadarLine(fit(" + you  rings $half/${rangeNm}nm"), RadarLine.Kind.DIM),
            RadarLine(text, RadarLine.Kind.DIM, spans = spans),
        )
    }

    /** Column names lined up with [row]. */
    val COLUMNS = "# ${"call".padEnd(8)}${"alt".padStart(5)} ${"kt".padStart(4)}${"nm".padStart(5)}"

    private fun list(contacts: List<Contact>, expanded: Set<String>, waiting: Boolean): List<RadarLine> {
        if (waiting) return emptyList()
        if (contacts.isEmpty()) return listOf(RadarLine(" no aircraft in range", RadarLine.Kind.DIM))
        val out = mutableListOf(RadarLine(COLUMNS, RadarLine.Kind.COLUMNS))
        contacts.filter { it.label != null }.forEach { c ->
            val a = c.aircraft
            val kind = if (a.alert != null) RadarLine.Kind.ALERT else RadarLine.Kind.ROW
            val r = row(c)
            out += RadarLine(r, kind, hex = a.hex, spans = listOf(Span(0, 1, altTint(a))))
            subRow(c).takeIf { it.isNotBlank() }?.let { out += RadarLine(fit(it), RadarLine.Kind.DIM, hex = a.hex) }
            if (a.hex in expanded) out += details(c).map { RadarLine(fit(it), RadarLine.Kind.DIM, hex = a.hex, spans = listOf(Span(0, minOf(it.length, WIDTH), Tint.CYAN))) }
        }
        val more = contacts.count { it.label == null }
        if (more > 0) out += RadarLine(" +$more more further out", RadarLine.Kind.DIM)
        out += RadarLine(" tap a flight for details", RadarLine.Kind.DIM)
        return out
    }

    /** `1 BAW123  35k^ 450 12.3 NE`: label, callsign, height and climb, speed, distance, direction. */
    fun row(c: Contact): String {
        val a = c.aircraft
        val kt = a.speedKt?.roundToInt()?.toString() ?: "--"
        val s = "${c.label ?: ' '} ${a.name.take(8).padEnd(8)}${altText(a).padStart(5)}${climbText(a)}" +
            "${kt.padStart(4)}${dist(c.distanceNm).padStart(5)} ${Geo.compass(c.bearing)}"
        return fit(s)
    }

    /**
     * `  Ryanair  Boeing 737-800`: the airline (from the callsign) and the
     * aircraft in words. A private flight shows its aircraft and registration.
     */
    fun subRow(c: Contact): String {
        val a = c.aircraft
        val airline = AircraftNames.airline(a.callsign)
        val room = WIDTH - 2 - (airline?.let { it.length + 2 } ?: 0)
        val plane = AircraftNames.aircraftText(a.type, a.description, room)
        val parts = if (airline != null) {
            listOfNotNull(airline, plane)
        } else {
            val reg = a.registration?.takeIf { it != a.name }
            listOfNotNull(plane, reg?.takeIf { (plane?.length ?: 0) + it.length + 4 <= WIDTH })
        }
        if (parts.isEmpty()) return ""
        return fit("  " + parts.joinToString("  "))
    }

    private fun details(c: Contact): List<String> {
        val a = c.aircraft
        val out = mutableListOf<String>()
        // The feed's description, unless the line under the callsign already says it.
        a.description?.takeUnless { AircraftNames.titleCase(it) in subRow(c) }?.let { out += "  $it" }
        val trk = a.track?.let { "trk %03d".format(Locale.US, it.roundToInt() % 360) }
        out += "  " + listOfNotNull(a.type, a.registration?.let { "reg $it" }, trk).joinToString("  ")
        val vs = a.vertRateFpm?.let { (if (it > 0) "+" else "") + "$it fpm" }
        out += "  " + listOfNotNull(a.altFt?.let { "$it ft" } ?: if (a.onGround) "on ground" else null, vs).joinToString("  ")
        out += "  " + listOfNotNull(a.squawk?.let { "sq $it" }, "hex ${a.hex.uppercase()}", a.category?.let { "cat $it" }).joinToString(" ")
        out += "  " + "%.3f%s %.3f%s".format(Locale.US, abs(a.lat), if (a.lat >= 0) "N" else "S", abs(a.lon), if (a.lon >= 0) "E" else "W")
        out += "  brg %03d  seen %ds ago".format(Locale.US, c.bearing.roundToInt() % 360, a.seenPosSec.roundToInt())
        return out.filter { it.isNotBlank() }
    }

    private fun fit(s: String) = if (s.length <= WIDTH) s else s.take(WIDTH)
}
