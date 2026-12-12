package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The Sky and Time side app (`sky`): the Sun, the Moon, ISS passes and how
 * far the phone's clock is from GPS time. The app supplies a [SkyInput]
 * (location, ISS elements, clock readings); [SkyCalc] works out the sky
 * offline and [SkyFormat] turns it into 28-character terminal lines.
 */
enum class SkySection(val title: String, val names: List<String>) {
    SUN("sun", listOf("sun", "day")),
    MOON("moon", listOf("moon", "luna")),
    ISS("iss", listOf("iss", "station", "space")),
    CLOCK("clock", listOf("clock", "time", "gps")),
    ;

    companion object {
        fun named(word: String): SkySection? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/** A location fix. [fromGps] is false for a cell/Wi-Fi fix. */
data class SkyLocation(
    val observer: Observer,
    val accuracyMeters: Double? = null,
    val fromGps: Boolean = false,
)

/**
 * How far the phone's clock is from true time, in milliseconds; positive
 * means the phone is ahead. [vsGpsMs] comes from the GNSS chip's clock when it
 * reports one ([fromGnssClock]), otherwise from a GPS fix's timestamp, which
 * is only good to about a second. [vsNetworkMs] is against the network time
 * Android last got from the carrier or an NTP server.
 */
data class ClockReading(
    val vsGpsMs: Double? = null,
    val fromGnssClock: Boolean = false,
    /** Seconds since the GPS reading. */
    val gpsAgeSeconds: Long = 0,
    val vsNetworkMs: Double? = null,
    /** GPS time is ahead of UTC by this many leap seconds. */
    val leapSeconds: Int = GPS_LEAP_SECONDS,
) {
    companion object {
        /** Since 2017, and no more are planned before 2035. */
        const val GPS_LEAP_SECONDS = 18
    }
}

/** What the app knows. A null value with a problem shows the problem; with none, "waiting". */
data class SkyInput(
    val location: SkyLocation? = null,
    val locationProblem: String? = null,
    val tle: Tle? = null,
    val tleProblem: String? = null,
    val clock: ClockReading = ClockReading(),
    val gpsProblem: String? = null,
)

/** The Sun over one local day. Times are null when the Sun does not cross that line that day. */
data class SunDay(
    val dawn: Instant?,
    val rise: Instant?,
    val noon: Instant,
    val set: Instant?,
    val dusk: Instant?,
    val noonAltitude: Double,
    val riseAzimuth: Double?,
    val setAzimuth: Double?,
    val dayLength: Duration,
    /** Longer (+) or shorter than yesterday. */
    val change: Duration,
)

enum class MoonPhase(val label: String, val angle: Double) {
    NEW("new", 0.0), FIRST("1st qtr", 90.0), FULL("full", 180.0), LAST("3rd qtr", 270.0)
}

data class MoonInfo(
    /** 0 new, 90 first quarter, 180 full, 270 last quarter. */
    val phaseAngle: Double,
    val illumination: Double,
    val nextRise: Instant?,
    val nextSet: Instant?,
    /** The next new, first quarter, full and last quarter, soonest first. */
    val nextPhases: List<Pair<MoonPhase, Instant>>,
) {
    val waxing: Boolean get() = phaseAngle < 180
    val ageDays: Double get() = phaseAngle / 360 * SYNODIC_MONTH_DAYS

    /** "waxing gibbous", "full moon"... */
    val name: String
        get() = when {
            illumination < 0.03 -> "new moon"
            illumination > 0.97 -> "full moon"
            abs(illumination - 0.5) < 0.06 -> if (waxing) "first quarter" else "last quarter"
            illumination < 0.5 -> if (waxing) "waxing crescent" else "waning crescent"
            else -> if (waxing) "waxing gibbous" else "waning gibbous"
        }

    companion object {
        const val SYNODIC_MONTH_DAYS = 29.530589
    }
}

/** Everything [SkyCalc] works out; recomputed about once a minute. */
data class SkyReport(
    val sun: SunDay?,
    val moon: MoonInfo,
    val passes: List<SatPass>?,
)

object SkyCalc {
    /** Sun's centre at this altitude is sunrise or sunset (refraction and the disc's radius). */
    const val RISE_ALTITUDE = -0.833
    const val CIVIL_ALTITUDE = -6.0

    fun report(input: SkyInput, now: Instant, zone: ZoneId): SkyReport {
        val at = input.location?.observer
        val passes = if (at != null && input.tle != null) {
            runCatching { PassPredictor.passes(Sgp4(input.tle), at, now) }.getOrNull()
        } else {
            null
        }
        return SkyReport(
            sun = at?.let { sunDay(it, now.atZone(zone).toLocalDate(), zone) },
            moon = moon(at, now),
            passes = passes,
        )
    }

    fun sunDay(at: Observer, date: LocalDate, zone: ZoneId): SunDay {
        val today = sunTimes(at, date, zone)
        val yesterday = sunTimes(at, date.minusDays(1), zone)
        return today.copy(change = today.dayLength - yesterday.dayLength)
    }

    private fun sunTimes(at: Observer, date: LocalDate, zone: ZoneId): SunDay {
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val alt = { t: Instant -> Astro.sunPosition(t, at).altitude }
        val horizon = Astro.crossings(start, end, RISE_ALTITUDE, f = alt)
        val civil = Astro.crossings(start, end, CIVIL_ALTITUDE, f = alt)
        val rise = horizon.firstOrNull { it.second }?.first
        val set = horizon.lastOrNull { !it.second }?.first
        val noon = highest(start, end, alt)
        val noonAlt = alt(noon)
        val length = when {
            rise != null && set != null && set > rise -> Duration.between(rise, set)
            rise != null -> Duration.between(rise, end)
            set != null -> Duration.between(start, set)
            noonAlt > RISE_ALTITUDE -> Duration.ofDays(1)
            else -> Duration.ZERO
        }
        return SunDay(
            dawn = civil.firstOrNull { it.second }?.first,
            rise = rise,
            noon = noon,
            set = set,
            dusk = civil.lastOrNull { !it.second }?.first,
            noonAltitude = noonAlt,
            riseAzimuth = rise?.let { Astro.sunPosition(it, at).azimuth },
            setAzimuth = set?.let { Astro.sunPosition(it, at).azimuth },
            dayLength = length,
            change = Duration.ZERO,
        )
    }

    /** When [f] peaks in [from, to): a coarse scan, then golden-section search. */
    private fun highest(from: Instant, to: Instant, f: (Instant) -> Double): Instant {
        val step = Duration.ofMinutes(10)
        var best = from
        var t = from
        while (t < to) {
            if (f(t) > f(best)) best = t
            t += step
        }
        var lo = (best - step).toEpochMilli().toDouble()
        var hi = (best + step).toEpochMilli().toDouble()
        val g = 0.618033988749895
        repeat(40) {
            val a = hi - g * (hi - lo)
            val b = lo + g * (hi - lo)
            if (f(Instant.ofEpochMilli(a.toLong())) > f(Instant.ofEpochMilli(b.toLong()))) hi = b else lo = a
        }
        return Instant.ofEpochMilli(((lo + hi) / 2).toLong())
    }

    fun moon(at: Observer?, now: Instant): MoonInfo {
        var rise: Instant? = null
        var set: Instant? = null
        if (at != null) {
            val events = Astro.crossings(now, now + Duration.ofHours(48), RISE_ALTITUDE) { Astro.moonPosition(it, at).altitude }
            rise = events.firstOrNull { it.second }?.first
            set = events.firstOrNull { !it.second }?.first
        }
        return MoonInfo(Astro.moonPhaseAngle(now), Astro.moonIllumination(now), rise, set, nextPhases(now))
    }

    /** The next time the Moon reaches each [MoonPhase]. */
    fun nextPhases(now: Instant): List<Pair<MoonPhase, Instant>> =
        MoonPhase.entries.mapNotNull { p ->
            Astro.crossings(now, now + Duration.ofDays(31), 0.0, Duration.ofHours(6)) {
                sin(Math.toRadians(Astro.moonPhaseAngle(it) - p.angle))
            }.firstOrNull { it.second }?.let { p to it.first }
        }.sortedBy { it.second }
}

/** One line of the sky screen. */
data class SkyLine(val text: String, val kind: Kind) {
    enum class Kind {
        HEADER,

        /** Column names above a table. */
        COLUMNS,

        /** The headline figure of a section. */
        STAT,

        /** Something happening now: the Sun or Moon up, the ISS overhead. */
        ACTIVE,
        ROW,

        /** Notes and spacing. */
        DIM,

        /** Tappable: asks for location again. */
        PROBLEM,
    }
}

object SkyFormat {
    /** Same width as Signal Viewer, for the same 12sp font. */
    const val WIDTH = 28

    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val shortTime = DateTimeFormatter.ofPattern("h:mma", Locale.US)
    private val seconds = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US)
    private val utc = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    private val dayName = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val dayDate = DateTimeFormatter.ofPattern("EEE d", Locale.US)
    private val zoneName = DateTimeFormatter.ofPattern("zzz", Locale.US)

    private val BLANK = SkyLine("", SkyLine.Kind.DIM)

    fun lines(
        input: SkyInput,
        report: SkyReport,
        now: ZonedDateTime,
        sections: Set<SkySection> = SkySection.entries.toSet(),
    ): List<SkyLine> {
        val body = SkySection.entries.filter { it in sections }.mapIndexed { i, section ->
            val lines = when (section) {
                SkySection.SUN -> sun(input, report.sun, now)
                SkySection.MOON -> moon(report.moon, now, input.location != null)
                SkySection.ISS -> iss(input, report.passes, now)
                SkySection.CLOCK -> clock(input, now)
            }
            if (i == 0) lines else listOf(BLANK) + lines
        }.flatten()
        return listOf(place(input)) + body
    }

    /** `-- sun ---------------------` filling [WIDTH]. */
    fun header(title: String): SkyLine = SkyLine("-- $title ".padEnd(WIDTH, '-'), SkyLine.Kind.HEADER)

    private fun place(input: SkyInput): SkyLine {
        val loc = input.location ?: return input.locationProblem?.let { SkyLine(" $it", SkyLine.Kind.PROBLEM) }
            ?: SkyLine(" finding location...", SkyLine.Kind.DIM)
        val o = loc.observer
        val acc = loc.accuracyMeters?.let { " ±${it.roundToInt()}m" } ?: ""
        val src = if (loc.fromGps) "gps" else "net"
        return SkyLine(fit(" ${latLon(o.latitude, o.longitude)} $src$acc"), SkyLine.Kind.DIM)
    }

    fun latLon(lat: Double, lon: Double): String =
        "%.2f%s %.2f%s".format(Locale.US, abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")

    /** ` sunrise   7:12 AM  az 119`: a 9-wide label, an 8-wide value, then extra. */
    private fun row(label: String, value: String, extra: String = "", kind: SkyLine.Kind = SkyLine.Kind.ROW) =
        SkyLine(fit(" ${label.padEnd(9)}${value.padStart(8)}${if (extra.isEmpty()) "" else "  $extra"}"), kind)

    private fun fit(s: String) = if (s.length <= WIDTH) s else s.take(WIDTH)

    private fun at(t: Instant?, now: ZonedDateTime): String = t?.atZone(now.zone)?.format(time) ?: "--"

    private fun deg(d: Double) = d.roundToInt().toString()

    private fun sun(input: SkyInput, day: SunDay?, now: ZonedDateTime): List<SkyLine> {
        val head = header("sun")
        val at = input.location?.observer ?: return listOf(head, needLocation(input))
        day ?: return listOf(head, needLocation(input))
        val pos = Astro.sunPosition(now.toInstant(), at)
        val up = pos.altitude > SkyCalc.RISE_ALTITUDE
        val nowLine = SkyLine(
            fit(" ${if (up) "up" else "down"} now  alt ${deg(pos.altitude)}  az ${deg(pos.azimuth)} ${compassPoint(pos.azimuth)}"),
            if (up) SkyLine.Kind.ACTIVE else SkyLine.Kind.STAT,
        )
        val out = mutableListOf(head, nowLine)
        if (day.rise == null && day.set == null) {
            out += row(if (day.noonAltitude > SkyCalc.RISE_ALTITUDE) "midnight sun" else "polar night", "")
        }
        out += row("dawn", at(day.dawn, now))
        day.rise?.let { out += row("sunrise", at(it, now), "az ${deg(day.riseAzimuth ?: 0.0)}") }
        out += row("noon", at(day.noon, now), "alt ${deg(day.noonAltitude)}")
        day.set?.let { out += row("sunset", at(it, now), "az ${deg(day.setAzimuth ?: 0.0)}") }
        out += row("dusk", at(day.dusk, now))
        out += row("day", hm(day.dayLength), signed(day.change))
        return out
    }

    private fun needLocation(input: SkyInput): SkyLine =
        input.locationProblem?.let { SkyLine(" $it", SkyLine.Kind.PROBLEM) } ?: SkyLine(" waiting for location", SkyLine.Kind.DIM)

    /** `9h 19m`. */
    private fun hm(d: Duration): String {
        val m = (d.seconds / 60.0).roundToLong()
        return "${m / 60}h ${"%02d".format(m % 60)}m"
    }

    /** `+1m 02s`, `-45s`. */
    private fun signed(d: Duration): String {
        val s = d.seconds
        val sign = if (s < 0) "-" else "+"
        val a = abs(s)
        return if (a >= 60) "$sign${a / 60}m ${"%02d".format(a % 60)}s" else "$sign${a}s"
    }

    private fun moon(m: MoonInfo, now: ZonedDateTime, located: Boolean): List<SkyLine> {
        val out = mutableListOf(header("moon"))
        out += SkyLine(fit(" ${m.name} ${(m.illumination * 100).roundToInt()}%"), SkyLine.Kind.STAT)
        out += row("age", "%.1f d".format(Locale.US, m.ageDays), MoonArt.bar(m))
        if (located) {
            fun day(t: Instant?): String {
                t ?: return ""
                val d = t.atZone(now.zone).toLocalDate()
                return when (d) {
                    now.toLocalDate() -> "today"
                    now.toLocalDate().plusDays(1) -> "tmrw"
                    else -> d.format(dayName)
                }
            }
            listOf("moonrise" to m.nextRise, "moonset" to m.nextSet).sortedBy { it.second ?: Instant.MAX }.forEach { (label, t) ->
                out += row(label, at(t, now), day(t))
            }
        }
        m.nextPhases.forEach { (phase, t) ->
            val z = t.atZone(now.zone)
            out += SkyLine(fit(" ${phase.label.padEnd(9)}${z.format(dayDate).padEnd(7)}${z.format(time).padStart(8)}"), SkyLine.Kind.ROW)
        }
        return out
    }

    private fun iss(input: SkyInput, passes: List<SatPass>?, now: ZonedDateTime): List<SkyLine> {
        val out = mutableListOf(header("iss"))
        val tle = input.tle
        if (tle == null) {
            out += input.tleProblem?.let { SkyLine(" $it", SkyLine.Kind.DIM) } ?: SkyLine(" getting orbit...", SkyLine.Kind.DIM)
            return out
        }
        val instant = now.toInstant()
        val state = runCatching { Sgp4(tle).at(instant) }.getOrNull()
        if (state != null) {
            val (lat, lon, h) = Topo.subpoint(state, instant)
            out += SkyLine(fit(" over ${latLon(lat, lon)}"), SkyLine.Kind.STAT)
            out += SkyLine(fit(" ${h.roundToInt()} km up  %.2f km/s".format(Locale.US, state.speed)), SkyLine.Kind.ROW)
            input.location?.let { loc ->
                val look = Topo.lookAngle(state, instant, loc.observer)
                val up = look.altitude > 0
                out += SkyLine(
                    fit(" ${if (up) "UP NOW" else "from here"} alt ${deg(look.altitude)} az ${deg(look.azimuth)}"),
                    if (up) SkyLine.Kind.ACTIVE else SkyLine.Kind.ROW,
                )
            }
        }
        val age = Duration.between(tle.epoch, instant)
        out += SkyLine(
            fit(" orbit data %.1f days old".format(Locale.US, age.seconds / 86400.0)),
            if (age > Duration.ofDays(14)) SkyLine.Kind.PROBLEM else SkyLine.Kind.DIM,
        )
        input.tleProblem?.let { out += SkyLine(" $it", SkyLine.Kind.DIM) }
        if (input.location == null) {
            out += needLocation(input)
            return out
        }
        passes ?: return out
        if (passes.isEmpty()) {
            out += SkyLine(" no passes over 10 deg", SkyLine.Kind.DIM)
            out += SkyLine(" in the next 2 days", SkyLine.Kind.DIM)
            return out
        }
        out += SkyLine(" day  rise    len el path", SkyLine.Kind.COLUMNS)
        passes.forEach { p ->
            val rise = p.rise.atZone(now.zone)
            val mins = ((Duration.between(p.rise, p.set).seconds + 30) / 60).toString() + "m"
            val path = "${compassPoint(p.riseAzimuth)}-${compassPoint(p.setAzimuth)}"
            val text = " ${rise.format(dayName)} ${rise.format(shortTime).padStart(7)} ${mins.padStart(3)} " +
                "${deg(p.maxElevation).padStart(2)} ${path.padEnd(5)}${if (p.visible) " *" else ""}"
            val live = instant >= p.rise && instant <= p.set
            out += SkyLine(
                fit(text.trimEnd()),
                when {
                    live -> SkyLine.Kind.ACTIVE
                    p.visible -> SkyLine.Kind.ROW
                    else -> SkyLine.Kind.DIM
                },
            )
        }
        if (passes.any { it.visible }) out += SkyLine(" * bright, sky dark: look!", SkyLine.Kind.DIM)
        return out
    }

    private fun clock(input: SkyInput, now: ZonedDateTime): List<SkyLine> {
        val c = input.clock
        val out = mutableListOf(header("clock"))
        val utcNow = now.withZoneSameInstant(ZoneOffset.UTC)
        out += SkyLine(fit(" ${now.format(seconds)} ${now.format(zoneName)}"), SkyLine.Kind.STAT)
        out += row("utc", utcNow.format(utc))
        out += row("gps", utcNow.plusSeconds(c.leapSeconds.toLong()).format(utc), "+${c.leapSeconds}s")
        if (c.vsGpsMs != null) {
            out += row("vs gps", offset(c.vsGpsMs), if (c.vsGpsMs >= 0) "fast" else "slow", grade(c.vsGpsMs))
            val src = if (c.fromGnssClock) "gnss clock" else "gps fix ±1s"
            out += SkyLine(fit(" $src, ${ago(c.gpsAgeSeconds)}"), SkyLine.Kind.DIM)
        } else {
            out += input.gpsProblem?.let { SkyLine(" $it", SkyLine.Kind.PROBLEM) }
                ?: SkyLine(" vs gps   waiting for fix", SkyLine.Kind.DIM)
        }
        out += if (c.vsNetworkMs != null) {
            row("vs net", offset(c.vsNetworkMs), if (c.vsNetworkMs >= 0) "fast" else "slow", grade(c.vsNetworkMs))
        } else {
            SkyLine(" vs net   no network time", SkyLine.Kind.DIM)
        }
        return out
    }

    /** `84 ms`, `1.25 s`, `2m 05s`. Unsigned; the row says fast or slow. */
    fun offset(ms: Double): String {
        val a = abs(ms)
        return when {
            a < 1000 -> "${a.roundToInt()} ms"
            a < 60_000 -> "%.2f s".format(Locale.US, a / 1000)
            else -> signed(Duration.ofMillis(a.toLong())).drop(1)
        }
    }

    /** Within a quarter second reads as spot on; over two seconds needs fixing. */
    private fun grade(ms: Double): SkyLine.Kind = when {
        abs(ms) <= 250 -> SkyLine.Kind.ACTIVE
        abs(ms) <= 2000 -> SkyLine.Kind.ROW
        else -> SkyLine.Kind.PROBLEM
    }

    private fun ago(s: Long) = if (s < 2) "now" else if (s < 120) "${s}s ago" else "${s / 60}m ago"
}

/** A small ASCII moon: lit part as `#`, dark as `.`, waxing fills from the right. */
object MoonArt {
    fun bar(m: MoonInfo, width: Int = 6): String {
        val lit = (m.illumination * width).roundToInt().coerceIn(0, width)
        return if (m.waxing) "[" + ".".repeat(width - lit) + "#".repeat(lit) + "]"
        else "[" + "#".repeat(lit) + ".".repeat(width - lit) + "]"
    }
}
