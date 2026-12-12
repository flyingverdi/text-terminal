package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The ATC Radio side app (`atc`): nearby airports, their radio frequencies
 * and current weather (METAR/TAF), in the same 28-character terminal style as
 * Sky and Time.
 *
 * Audio is not played here. LiveATC.net's terms forbid third-party players
 * and linking to its streams without permission, so "listen" hands the
 * airport over to LiveATC's own web player or app (see [AtcLinks]).
 */
enum class AtcTab(val title: String, val names: List<String>) {
    NEAR("near", listOf("near", "nearby", "list")),
    FREQ("freq", listOf("freq", "freqs", "radio", "tune")),
    WX("wx", listOf("wx", "metar", "taf", "weather")),
    ;

    companion object {
        fun named(word: String): AtcTab? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/** One radio frequency: [kind] is a short type such as TWR, GND, ATIS or CTAF. */
data class Freq(val kind: String, val mhz: Double) {
    /** `118.700`: always three decimals, as on a radio. */
    val text: String get() = String.format(Locale.US, "%.3f", mhz)
}

data class Airport(
    val ident: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationFt: Int?,
    /** L, M or S: large, medium or small airport. */
    val size: Char,
    val iata: String,
    val freqs: List<Freq>,
) {
    val towered: Boolean get() = freqs.any { it.kind == "TWR" }

    /** The frequency most worth listening to: tower, else the common traffic frequency. */
    val primary: Freq
        get() = PRIMARY.firstNotNullOfOrNull { k -> freqs.firstOrNull { it.kind == k } } ?: freqs.first()

    /** Frequencies in the order a flight uses them, then the rest. */
    val sortedFreqs: List<Freq>
        get() = freqs.sortedWith(compareBy({ ORDER.indexOf(it.kind).let { i -> if (i < 0) ORDER.size else i } }, { it.mhz }))

    companion object {
        private val PRIMARY = listOf("TWR", "CTAF", "UNIC", "A/G", "AFIS", "RDO", "APP")
        val ORDER = listOf(
            "ATIS", "AWOS", "ASOS", "CLD", "DEL", "GND", "RMP", "TWR", "CTAF", "UNIC", "A/G", "AFIS",
            "DEP", "APP", "ARR", "RDR", "CNTR", "ACC", "FSS", "RDO", "INFO",
        )
    }
}

/** The bundled airport list (OurAirports, public domain): parsing, lookup and distance. */
object AirportDb {
    /** Parses lines of `app/src/main/assets/airports.tsv`; see scripts/build-airports.py. */
    fun parse(lines: Sequence<String>): List<Airport> = lines.mapNotNull(::parseLine).toList()

    fun parseLine(line: String): Airport? {
        if (line.isBlank() || line.startsWith("#")) return null
        val f = line.split('\t')
        if (f.size < 8) return null
        val freqs = f[7].split(' ').mapNotNull { e ->
            val kind = e.substringBefore('=', "")
            val mhz = e.substringAfter('=', "").toDoubleOrNull()
            if (kind.isEmpty() || mhz == null) null else Freq(kind, mhz)
        }
        if (freqs.isEmpty()) return null
        return Airport(
            ident = f[0].uppercase(),
            name = f[1],
            latitude = f[2].toDoubleOrNull() ?: return null,
            longitude = f[3].toDoubleOrNull() ?: return null,
            elevationFt = f[4].toIntOrNull(),
            size = f[5].firstOrNull() ?: 'S',
            iata = f[6].uppercase(),
            freqs = freqs,
        )
    }

    /** By ICAO identifier (`KSFO`), then IATA code (`SFO`), then US FAA code without the K (`SFO` for KSFO). */
    fun find(airports: List<Airport>, code: String): Airport? {
        val c = code.trim().uppercase()
        if (c.isEmpty()) return null
        return airports.firstOrNull { it.ident == c }
            ?: airports.filter { it.iata == c }.minByOrNull { sizeRank(it.size) }
            ?: if (c.length == 3) airports.firstOrNull { it.ident == "K$c" } else null
    }

    private fun sizeRank(size: Char) = "LMS".indexOf(size).let { if (it < 0) 3 else it }

    /** The [count] airports nearest [from] that pass [filter], with distance and bearing. */
    fun nearest(
        airports: List<Airport>,
        from: Observer,
        count: Int,
        filter: (Airport) -> Boolean = { true },
    ): List<Nearby> = airports.asSequence()
        .filter(filter)
        .map { Nearby(it, Geo.distanceNm(from.latitude, from.longitude, it.latitude, it.longitude), 0.0) }
        .sortedBy { it.distanceNm }
        .take(count)
        .map { it.copy(bearingDeg = Geo.bearingDeg(from.latitude, from.longitude, it.airport.latitude, it.airport.longitude)) }
        .toList()
}

data class Nearby(val airport: Airport, val distanceNm: Double, val bearingDeg: Double)

object Geo {
    private const val EARTH_RADIUS_NM = 3440.065

    fun distanceNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_NM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Initial true bearing from the first point to the second, 0..360. */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    private val COMPASS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun compass(deg: Double): String = COMPASS[(((deg % 360) + 360) % 360 / 45 + 0.5).toInt() % 8]
}

/** Flight category from ceiling and visibility, as on aviation weather maps. */
enum class FlightCategory { VFR, MVFR, IFR, LIFR }

data class CloudLayer(val cover: String, val feet: Int?, val extra: String = "") {
    val isCeiling: Boolean get() = cover in setOf("BKN", "OVC", "VV")
    val text: String get() = cover + (feet?.let { String.format(Locale.US, "%03d", it / 100) } ?: "") + extra
}

/** The parts of a METAR the screen shows. Values are null when the report leaves them out. */
data class Metar(
    val station: String,
    val raw: String,
    /** Day of month, hour and minute (UTC) it was observed. */
    val day: Int?,
    val hour: Int?,
    val minute: Int?,
    /** Null with [windKt] > 0 means variable. */
    val windDir: Int?,
    val windKt: Int?,
    val gustKt: Int?,
    val visSm: Double?,
    val visPlus: Boolean,
    val clouds: List<CloudLayer>,
    val weather: List<String>,
    val tempC: Int?,
    val dewC: Int?,
    val altimInHg: Double?,
    val altimHpa: Int?,
) {
    /** Lowest broken or overcast layer, or vertical visibility, in feet. */
    val ceilingFt: Int? get() = clouds.filter { it.isCeiling }.mapNotNull { it.feet }.minOrNull()

    val category: FlightCategory?
        get() {
            val c = ceilingFt
            val v = visSm
            if (c == null && v == null) return null
            fun cat(ceil: Int?, vis: Double?): FlightCategory = when {
                (ceil != null && ceil < 500) || (vis != null && vis < 1) -> FlightCategory.LIFR
                (ceil != null && ceil < 1000) || (vis != null && vis < 3) -> FlightCategory.IFR
                (ceil != null && ceil <= 3000) || (vis != null && vis <= 5) -> FlightCategory.MVFR
                else -> FlightCategory.VFR
            }
            return cat(c, v)
        }

    /** When it was observed, worked out against [now] (the report gives only day and time). */
    fun observedAt(now: Instant): Instant? {
        val d = day ?: return null
        val h = hour ?: return null
        val m = minute ?: return null
        val utcNow = now.atZone(ZoneOffset.UTC)
        var month = utcNow.withDayOfMonth(1)
        if (d > utcNow.dayOfMonth + 1) month = month.minusMonths(1)
        if (d > month.toLocalDate().lengthOfMonth()) return null
        return ZonedDateTime.of(month.year, month.monthValue, d, h, m, 0, 0, ZoneOffset.UTC).toInstant()
    }

    companion object {
        private val TIME = Regex("^(\\d{2})(\\d{2})(\\d{2})Z$")
        private val WIND = Regex("^(\\d{3}|VRB)(\\d{2,3})(?:G(\\d{2,3}))?(KT|MPS|KMH)$")
        private val VIS_SM = Regex("^([PM])?(\\d+)?(?:(\\d)/(\\d{1,2}))?SM$")
        private val VIS_M = Regex("^(\\d{4})(?:NDV)?$")
        private val CLOUD = Regex("^(FEW|SCT|BKN|OVC|VV)(\\d{3}|///)(CB|TCU|///)?$")
        private val TEMP = Regex("^(M)?(\\d{2})/(M)?(\\d{2})?$")
        private val ALT_A = Regex("^A(\\d{4})$")
        private val ALT_Q = Regex("^Q(\\d{4})$")
        private val WX = Regex(
            "^(?:[-+]|VC)?(?:MI|BC|PR|DR|BL|SH|TS|FZ)?(?:DZ|RA|SN|SG|IC|PL|GR|GS|UP|BR|FG|FU|VA|DU|SA|HZ|PY|PO|SQ|FC|SS|DS)+$|^TS$|^VCSH$",
        )

        /** Parses one METAR or SPECI line. Null if it has no station. */
        fun parse(text: String): Metar? {
            val tokens = text.trim().split(Regex("\\s+")).toMutableList()
            while (tokens.isNotEmpty() && tokens.first() in setOf("METAR", "SPECI", "COR", "AMD")) tokens.removeAt(0)
            val station = tokens.firstOrNull()?.takeIf { it.length in 3..4 && it.all(Char::isLetterOrDigit) }
                ?: return null
            var day: Int? = null
            var hour: Int? = null
            var minute: Int? = null
            var windDir: Int? = null
            var windKt: Int? = null
            var gust: Int? = null
            var vis: Double? = null
            var visPlus = false
            val clouds = mutableListOf<CloudLayer>()
            val weather = mutableListOf<String>()
            var temp: Int? = null
            var dew: Int? = null
            var altIn: Double? = null
            var altHpa: Int? = null
            var i = 1
            while (i < tokens.size) {
                val t = tokens[i]
                if (t == "RMK" || t == "TEMPO" || t == "BECMG" || t == "NOSIG") break
                val next = tokens.getOrNull(i + 1)
                when {
                    TIME.matches(t) && day == null -> TIME.find(t)!!.destructured.let { (d, h, m) ->
                        day = d.toInt(); hour = h.toInt(); minute = m.toInt()
                    }
                    WIND.matches(t) -> WIND.find(t)!!.groupValues.let { g ->
                        val factor = when (g[4]) { "MPS" -> 1.943844; "KMH" -> 0.539957; else -> 1.0 }
                        windDir = g[1].toIntOrNull()
                        windKt = (g[2].toInt() * factor).roundToInt()
                        gust = g[3].toIntOrNull()?.let { (it * factor).roundToInt() }
                    }
                    t == "CAVOK" -> {
                        vis = 6.2
                        visPlus = true
                    }
                    // "1 1/2SM": a whole number, then the fraction as the next token.
                    t.all(Char::isDigit) && t.length == 1 && next != null && next.contains('/') && next.endsWith("SM") -> {
                        VIS_SM.find(next)?.groupValues?.let { g ->
                            val frac = if (g[3].isNotEmpty()) g[3].toDouble() / g[4].toDouble() else 0.0
                            vis = t.toDouble() + frac
                        }
                        i++
                    }
                    VIS_SM.matches(t) -> VIS_SM.find(t)!!.groupValues.let { g ->
                        val whole = g[2].toDoubleOrNull() ?: 0.0
                        val frac = if (g[3].isNotEmpty()) g[3].toDouble() / g[4].toDouble() else 0.0
                        vis = whole + frac
                        visPlus = g[1] == "P"
                    }
                    VIS_M.matches(t) && vis == null && windKt != null -> {
                        val m = t.take(4).toInt()
                        visPlus = m == 9999
                        vis = m / 1609.344
                    }
                    t in setOf("CLR", "SKC", "NSC", "NCD") -> clouds += CloudLayer(t, null)
                    CLOUD.matches(t) -> CLOUD.find(t)!!.groupValues.let { g ->
                        clouds += CloudLayer(g[1], g[2].toIntOrNull()?.times(100), g[3].takeIf { it.isNotEmpty() && it != "///" } ?: "")
                    }
                    TEMP.matches(t) -> TEMP.find(t)!!.groupValues.let { g ->
                        temp = g[2].toInt() * if (g[1] == "M") -1 else 1
                        dew = g[4].toIntOrNull()?.times(if (g[3] == "M") -1 else 1)
                    }
                    ALT_A.matches(t) -> altIn = t.drop(1).toInt() / 100.0
                    ALT_Q.matches(t) -> altHpa = t.drop(1).toInt()
                    WX.matches(t) -> weather += t
                }
                i++
            }
            return Metar(
                station, text.trim(), day, hour, minute, windDir, windKt, gust, vis, visPlus,
                clouds, weather, temp, dew, altIn, altHpa,
            )
        }
    }
}

/** Plain words for common weather codes: `-RA` is "light rain". */
object WxWords {
    private val PARTS = listOf(
        "VC" to "nearby", "MI" to "shallow", "BC" to "patchy", "PR" to "partial", "DR" to "drifting",
        "BL" to "blowing", "SH" to "showers", "TS" to "thunderstorm", "FZ" to "freezing",
        "DZ" to "drizzle", "RA" to "rain", "SN" to "snow", "SG" to "snow grains", "IC" to "ice crystals",
        "PL" to "ice pellets", "GR" to "hail", "GS" to "small hail", "UP" to "precip", "BR" to "mist",
        "FG" to "fog", "FU" to "smoke", "VA" to "ash", "DU" to "dust", "SA" to "sand", "HZ" to "haze",
        "PY" to "spray", "PO" to "dust whirls", "SQ" to "squalls", "FC" to "funnel cloud",
        "SS" to "sandstorm", "DS" to "duststorm",
    ).toMap()

    fun describe(code: String): String {
        var c = code
        val words = mutableListOf<String>()
        if (c.startsWith("-")) { words += "light"; c = c.drop(1) }
        if (c.startsWith("+")) { words += "heavy"; c = c.drop(1) }
        c.chunked(2).forEach { words += PARTS[it] ?: it }
        return words.joinToString(" ")
    }
}

/** Where "listen" goes. Only LiveATC's own pages and app: its terms bar third-party players. */
object AtcLinks {
    const val LIVEATC_APP = "net.liveatc.liveatc_app"

    /** LiveATC's search page for an airport, which lists its feeds with LiveATC's own player. */
    fun liveAtcSearch(ident: String): String = "https://www.liveatc.net/search/?icao=${ident.lowercase()}"

    fun liveAtcAppStore(): String = "market://details?id=$LIVEATC_APP"
}

/** The latest weather fetched for one airport. */
data class AtcWeather(
    val ident: String,
    val metar: Metar? = null,
    val taf: List<String> = emptyList(),
    val fetchedAt: Instant? = null,
    val loading: Boolean = false,
    val problem: String? = null,
)

data class AtcInput(
    /** Null until the airport list has loaded. */
    val airports: List<Airport>? = null,
    val location: Observer? = null,
    val locationProblem: String? = null,
    val selected: Airport? = null,
    /** The frequency shown in the radio box; the airport's [Airport.primary] when null. */
    val tuned: Freq? = null,
    val weather: AtcWeather? = null,
    val liveAtcAppInstalled: Boolean = false,
    /** A typed code that matched no airport. */
    val notFound: String? = null,
)

/** What a tap on a line does. */
sealed interface AtcTap {
    data class Select(val ident: String) : AtcTap
    data class Tune(val freq: Freq) : AtcTap
    data object ListenWeb : AtcTap
    data object ListenApp : AtcTap
    data object GetApp : AtcTap
    data object Problem : AtcTap
    data object RefreshWx : AtcTap
}

data class AtcLine(val text: String, val kind: Kind, val tap: AtcTap? = null) {
    enum class Kind { HEADER, COLUMNS, STAT, ACTIVE, ROW, DIM, PROBLEM, LINK, VFR, MVFR, IFR, LIFR }
}

/** Turns an [AtcInput] into [WIDTH]-character terminal lines for one tab. */
object AtcFormat {
    const val WIDTH = 28

    private val BLANK = AtcLine("", AtcLine.Kind.DIM)

    fun header(title: String): AtcLine = AtcLine("-- $title ".padEnd(WIDTH, '-'), AtcLine.Kind.HEADER)

    fun lines(input: AtcInput, tab: AtcTab, now: Instant): List<AtcLine> {
        if (input.airports == null) return listOf(AtcLine(" loading airports...", AtcLine.Kind.DIM))
        val top = listOfNotNull(input.notFound?.let { AtcLine(" no airport '$it'".take(WIDTH), AtcLine.Kind.PROBLEM) })
        return top + when (tab) {
            AtcTab.NEAR -> near(input)
            AtcTab.FREQ -> freq(input)
            AtcTab.WX -> wx(input, now)
        }
    }

    // ---- near -------------------------------------------------------------

    private fun near(input: AtcInput): List<AtcLine> {
        val here = input.location ?: return listOf(
            input.locationProblem?.let { AtcLine(" $it", AtcLine.Kind.PROBLEM, AtcTap.Problem) }
                ?: AtcLine(" finding location...", AtcLine.Kind.DIM),
            BLANK,
            AtcLine(" or type: atc KSFO", AtcLine.Kind.DIM),
        )
        val airports = input.airports.orEmpty()
        val towered = AirportDb.nearest(airports, here, 6) { it.towered }
        val others = AirportDb.nearest(airports, here, 8) { !it.towered }
        val out = mutableListOf(
            AtcLine(" " + latLon(here.latitude, here.longitude), AtcLine.Kind.DIM),
            header("towered"),
            AtcLine(" id   dist dir freq", AtcLine.Kind.COLUMNS),
        )
        towered.forEach { out += nearRow(it, input.selected) }
        out += BLANK
        out += header("untowered")
        others.forEach { out += nearRow(it, input.selected) }
        out += BLANK
        out += AtcLine(" tap an airport to tune in", AtcLine.Kind.DIM)
        return out
    }

    /** ` KSFO 4.1nm NW TWR  120.500`, 28 wide at most. */
    fun nearRow(n: Nearby, selected: Airport?): AtcLine {
        val a = n.airport
        val f = a.primary
        val text = " ${a.ident.padEnd(4)} ${distance(n.distanceNm).padStart(5)} ${Geo.compass(n.bearingDeg).padEnd(2)} " +
            "${f.kind.padEnd(4)} ${f.text}"
        val kind = if (selected?.ident == a.ident) AtcLine.Kind.ACTIVE else AtcLine.Kind.ROW
        return AtcLine(text.take(WIDTH), kind, AtcTap.Select(a.ident))
    }

    fun distance(nm: Double): String = when {
        nm < 10 -> String.format(Locale.US, "%.1fnm", nm)
        nm < 1000 -> "${nm.roundToInt()}nm"
        else -> "${(nm / 1000).roundToInt()}knm"
    }

    fun latLon(lat: Double, lon: Double): String = String.format(
        Locale.US,
        "%.2f%s %.2f%s",
        kotlin.math.abs(lat), if (lat >= 0) "N" else "S", kotlin.math.abs(lon), if (lon >= 0) "E" else "W",
    )

    // ---- freq -------------------------------------------------------------

    private fun noAirport(): List<AtcLine> = listOf(
        AtcLine(" no airport picked", AtcLine.Kind.DIM),
        AtcLine(" tap one under near, or", AtcLine.Kind.DIM),
        AtcLine(" type: atc KSFO", AtcLine.Kind.DIM),
    )

    private fun freq(input: AtcInput): List<AtcLine> {
        val a = input.selected ?: return noAirport()
        val tuned = input.tuned?.takeIf { it in a.freqs } ?: a.primary
        val out = mutableListOf<AtcLine>()
        out += airportHead(a, input.location)
        out += BLANK
        out += radio(a, tuned)
        out += BLANK
        out += header("frequencies")
        a.sortedFreqs.forEach { f ->
            val on = f == tuned
            out += AtcLine(
                (if (on) ">" else " ") + "${f.kind.padEnd(5)} ${f.text.padStart(7)}" + (if (on) "  <" else ""),
                if (on) AtcLine.Kind.ACTIVE else AtcLine.Kind.ROW,
                AtcTap.Tune(f),
            )
        }
        out += BLANK
        out += listen(input)
        return out
    }

    private fun airportHead(a: Airport, here: Observer?): List<AtcLine> {
        val code = if (a.iata.isNotEmpty()) "${a.ident} / ${a.iata}" else a.ident
        val out = mutableListOf(header(code))
        wrap(a.name, WIDTH - 1).forEach { out += AtcLine(" $it", AtcLine.Kind.STAT) }
        val elev = a.elevationFt?.let { "  ${it}ft" } ?: ""
        out += AtcLine(" ${latLon(a.latitude, a.longitude)}$elev".take(WIDTH), AtcLine.Kind.DIM)
        if (here != null) {
            val d = Geo.distanceNm(here.latitude, here.longitude, a.latitude, a.longitude)
            val b = Geo.bearingDeg(here.latitude, here.longitude, a.latitude, a.longitude)
            out += AtcLine(
                " ${distance(d)} ${Geo.compass(b)} of you (${b.roundToInt().toString().padStart(3, '0')}°)",
                AtcLine.Kind.DIM,
            )
        }
        return out
    }

    /**
     * A little radio face:
     * ```
     *  .------------------------.
     *  | KSFO  TWR              |
     *  |   [ 120.500 ]  MHz     |
     *  '------------------------'
     * ```
     */
    fun radio(a: Airport, tuned: Freq): List<AtcLine> {
        val inner = WIDTH - 4
        fun row(s: String) = AtcLine(" |" + s.padEnd(inner).take(inner) + "|", AtcLine.Kind.ACTIVE)
        return listOf(
            AtcLine(" ." + "-".repeat(inner) + ".", AtcLine.Kind.DIM),
            row(" ${a.ident}  ${tuned.kind}"),
            row("   [ ${tuned.text} ]  MHz"),
            AtcLine(" '" + "-".repeat(inner) + "'", AtcLine.Kind.DIM),
        )
    }

    private fun listen(input: AtcInput): List<AtcLine> {
        val out = mutableListOf(
            header("listen"),
            AtcLine(" > liveatc.net feeds", AtcLine.Kind.LINK, AtcTap.ListenWeb),
        )
        out += if (input.liveAtcAppInstalled) {
            AtcLine(" > open liveatc app", AtcLine.Kind.LINK, AtcTap.ListenApp)
        } else {
            AtcLine(" > get liveatc app", AtcLine.Kind.LINK, AtcTap.GetApp)
        }
        out += AtcLine(" audio plays in liveatc;", AtcLine.Kind.DIM)
        out += AtcLine(" not every airport has", AtcLine.Kind.DIM)
        out += AtcLine(" a feed", AtcLine.Kind.DIM)
        return out
    }

    // ---- wx ---------------------------------------------------------------

    private fun wx(input: AtcInput, now: Instant): List<AtcLine> {
        val a = input.selected ?: return noAirport()
        val w = input.weather?.takeIf { it.ident == a.ident }
        val out = mutableListOf<AtcLine>()
        val m = w?.metar
        val age = m?.observedAt(now)?.let { Duration.between(it, now).toMinutes() }
        val ageText = age?.let { if (it < 0) "" else " ${formatAge(it)}" } ?: ""
        out += header("${a.ident} metar$ageText")
        when {
            w == null || (w.loading && m == null) -> out += AtcLine(" fetching weather...", AtcLine.Kind.DIM)
            m == null -> out += AtcLine(" ${w.problem ?: "no metar for ${a.ident}"}".take(WIDTH), AtcLine.Kind.PROBLEM, AtcTap.RefreshWx)
            else -> out += metarLines(m)
        }
        if (w != null && m != null && w.problem != null) out += AtcLine(" ${w.problem}".take(WIDTH), AtcLine.Kind.PROBLEM, AtcTap.RefreshWx)
        if (w != null && w.taf.isNotEmpty()) {
            out += BLANK
            out += header("taf")
            w.taf.forEach { line ->
                val indent = if (line.startsWith("FM") || line.startsWith("TEMPO") || line.startsWith("BECMG") ||
                    line.startsWith("PROB")
                ) "  " else " "
                wrap(line, WIDTH - indent.length).forEachIndexed { i, part ->
                    out += AtcLine((if (i == 0) indent else "$indent  ") + part, AtcLine.Kind.ROW)
                }
            }
        }
        if (w != null && !w.loading) {
            out += BLANK
            out += AtcLine(" > refresh", AtcLine.Kind.LINK, AtcTap.RefreshWx)
        }
        out += AtcLine(" source: aviationweather.gov", AtcLine.Kind.DIM)
        return out
    }

    fun formatAge(minutes: Long): String = when {
        minutes < 60 -> "${minutes}m ago"
        minutes < 48 * 60 -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')} ago"
        else -> "${minutes / (24 * 60)}d ago"
    }

    fun metarLines(m: Metar): List<AtcLine> {
        val out = mutableListOf<AtcLine>()
        m.category?.let { c ->
            val kind = when (c) {
                FlightCategory.VFR -> AtcLine.Kind.VFR
                FlightCategory.MVFR -> AtcLine.Kind.MVFR
                FlightCategory.IFR -> AtcLine.Kind.IFR
                FlightCategory.LIFR -> AtcLine.Kind.LIFR
            }
            val time = if (m.hour != null && m.minute != null) {
                String.format(Locale.US, "  %02d%02dz", m.hour, m.minute)
            } else {
                ""
            }
            out += AtcLine(" [${c.name}]$time", kind)
        }
        out += stat("wind", wind(m))
        m.visSm?.let { out += stat("vis", visibility(it, m.visPlus)) }
        val sky = if (m.clouds.isEmpty()) null else m.clouds.joinToString(" ") { it.text }
        sky?.let { s -> wrap(s, WIDTH - 8).forEachIndexed { i, part -> out += stat(if (i == 0) "sky" else "", part) } }
        m.ceilingFt?.let { out += stat("ceil", "${it}ft") }
        if (m.weather.isNotEmpty()) {
            wrap(m.weather.joinToString(", ") { WxWords.describe(it) }, WIDTH - 8)
                .forEachIndexed { i, part -> out += stat(if (i == 0) "wx" else "", part) }
        }
        m.tempC?.let { t ->
            out += stat("temp", "${t}C" + (m.dewC?.let { "  dew ${it}C" } ?: ""))
        }
        when {
            m.altimInHg != null -> out += stat(
                "altim",
                String.format(Locale.US, "%.2f inHg", m.altimInHg),
            )
            m.altimHpa != null -> out += stat("qnh", "${m.altimHpa} hPa")
        }
        out += BLANK
        wrap(m.raw, WIDTH - 1).forEach { out += AtcLine(" $it", AtcLine.Kind.DIM) }
        return out
    }

    private fun stat(label: String, value: String) = AtcLine(" ${label.padEnd(6)} $value".take(WIDTH), AtcLine.Kind.STAT)

    fun wind(m: Metar): String {
        val kt = m.windKt ?: return "--"
        if (kt == 0) return "calm"
        val dir = m.windDir?.let { "${it.toString().padStart(3, '0')}° ${Geo.compass(it.toDouble())}" } ?: "variable"
        return "$dir ${kt}kt" + (m.gustKt?.let { " g$it" } ?: "")
    }

    fun visibility(sm: Double, plus: Boolean): String {
        val n = when {
            sm >= 10 -> "10"
            sm >= 3 -> sm.roundToInt().toString()
            else -> String.format(Locale.US, "%.2f", sm).trimEnd('0').trimEnd('.')
        }
        return (if (plus) "$n+" else n) + " sm"
    }

    /** Word-wraps [text] to lines of at most [width], breaking long words. */
    fun wrap(text: String, width: Int): List<String> {
        val lines = mutableListOf<String>()
        var line = StringBuilder()
        for (word0 in text.trim().split(Regex("\\s+"))) {
            var word = word0
            while (word.length > width) {
                if (line.isNotEmpty()) { lines += line.toString(); line = StringBuilder() }
                lines += word.take(width)
                word = word.drop(width)
            }
            if (word.isEmpty()) continue
            if (line.isEmpty()) {
                line.append(word)
            } else if (line.length + 1 + word.length <= width) {
                line.append(' ').append(word)
            } else {
                lines += line.toString()
                line = StringBuilder(word)
            }
        }
        if (line.isNotEmpty()) lines += line.toString()
        return lines
    }

    /** Splits a raw TAF into its report line and one line per FM/TEMPO/BECMG/PROB group. */
    fun splitTaf(raw: String): List<String> {
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = mutableListOf<StringBuilder>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val startsGroup = t.startsWith("FM") && t.length >= 8 && t.drop(2).all(Char::isDigit) ||
                t == "TEMPO" || t == "BECMG" || (t.startsWith("PROB") && tokens.getOrNull(i - 1)?.startsWith("PROB") != true)
            val afterProb = out.lastOrNull()?.let { sb -> sb.trim().split(' ').size == 1 && sb.startsWith("PROB") } == true
            if (out.isEmpty() || (startsGroup && !(afterProb && (t == "TEMPO" || t == "BECMG")))) {
                out += StringBuilder(t)
            } else {
                out.last().append(' ').append(t)
            }
            i++
        }
        return out.map { it.toString() }
    }
}
