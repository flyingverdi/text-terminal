package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Something worth looking up for: a meteor shower's peak, an eclipse, a
 * close pair, a planet at its best, a solstice. [title] fits 20 characters
 * and [detail] 24, so with the date they fit [SkyFormat.WIDTH].
 */
data class SkyEvent(
    val time: Instant,
    val title: String,
    val detail: String? = null,
    /** Eclipses and the big showers: shown brighter. */
    val major: Boolean = false,
)

/**
 * A yearly meteor shower: peak at solar longitude [solarLon] (J2000), about
 * [zhr] meteors an hour under a perfect sky with the radiant overhead, and
 * the radiant at [ra], [dec]. Figures from the International Meteor
 * Organization's working list.
 */
data class MeteorShower(val name: String, val solarLon: Double, val zhr: Int, val ra: Double, val dec: Double)

/**
 * Finds what is coming up in the sky, all worked out on the phone: meteor
 * shower peaks, solar and lunar eclipses (and whether they can be seen from
 * here), the Moon close to a bright planet, two planets close together,
 * oppositions, Mercury's and Venus's best evenings or mornings, and the
 * solstices and equinoxes.
 */
object SkyEvents {
    /** How far ahead to look; eclipses are rarer, so they get a year. */
    const val DAYS = 183L
    const val ECLIPSE_DAYS = 365L
    const val MOON_DAYS = 45L

    /** Closer than this, in degrees, counts as a close pair. */
    const val MOON_PAIR = 3.0
    const val PLANET_PAIR = 2.0

    val SHOWERS = listOf(
        MeteorShower("quadrantids", 283.15, 80, 230.0, 49.0),
        MeteorShower("lyrids", 32.32, 18, 271.0, 34.0),
        MeteorShower("eta aquariids", 45.5, 50, 338.0, -1.0),
        MeteorShower("s delta aquariids", 127.0, 25, 340.0, -16.0),
        MeteorShower("perseids", 140.0, 100, 48.0, 58.0),
        MeteorShower("draconids", 195.4, 10, 262.0, 54.0),
        MeteorShower("orionids", 208.0, 20, 95.0, 16.0),
        MeteorShower("n taurids", 230.0, 5, 58.0, 22.0),
        MeteorShower("leonids", 235.27, 15, 152.0, 22.0),
        MeteorShower("geminids", 262.2, 150, 112.0, 33.0),
        MeteorShower("ursids", 270.7, 10, 217.0, 75.0),
    )

    private val hour = DateTimeFormatter.ofPattern("ha", Locale.US)
    private val shortTime = DateTimeFormatter.ofPattern("h:mma", Locale.US)

    fun upcoming(at: Observer?, now: Instant, zone: ZoneId): List<SkyEvent> {
        val from = now - Duration.ofHours(12)
        val to = now + Duration.ofDays(DAYS)
        val out = mutableListOf<SkyEvent>()
        out += showers(at, from, to, zone)
        out += eclipses(at, from, now + Duration.ofDays(ECLIPSE_DAYS), zone)
        out += seasons(at, from, to, zone)
        out += moonPairs(at, from, now + Duration.ofDays(MOON_DAYS), zone)
        out += planetPairs(at, from, to, zone)
        out += planetsAtBest(at, from, to, zone)
        return out.filter { it.time >= from }.sortedBy { it.time }
    }

    // -- meteor showers -------------------------------------------------------

    private fun sunLon(t: Instant) = Ephemeris.sun(t).first

    /** When the Sun reaches ecliptic longitude [lon] (of date). */
    private fun sunAt(lon: Double, from: Instant, to: Instant): List<Instant> =
        Astro.crossings(from, to, 0.0, Duration.ofDays(1)) { sin(Math.toRadians(sunLon(it) - lon)) }
            .filter { it.second }.map { it.first }

    /** J2000 solar longitude to equinox of date: precession is about 1.4 degrees a century. */
    private fun ofDate(lonJ2000: Double, t: Instant) = lonJ2000 + 1.3970 * (Astro.julianDate(t) - 2451545.0) / 36525

    private fun showers(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> =
        SHOWERS.flatMap { s ->
            sunAt(ofDate(s.solarLon, from), from - Duration.ofDays(1), to).map { peak ->
                val moon = (Astro.moonIllumination(peak) * 100).roundToInt()
                val radiant = Equatorial(s.ra, s.dec)
                val view = at?.let { o -> bestView(o, peak, -12.0) { t -> Astro.horizontal(radiant, t, o) } }
                val time = view?.first ?: peak
                val whenText = when {
                    at == null -> ""
                    view == null -> " no dark sky"
                    view.second.altitude < 10 -> " low here"
                    else -> " best ${view.first.atZone(zone).format(hour)}"
                }
                SkyEvent(time, s.name, "${s.zhr}/h moon $moon%$whenText", major = s.zhr >= 50)
            }
        }

    // -- eclipses ---------------------------------------------------------------

    private fun eclipses(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> =
        Eclipses.between(from, to).map { e ->
            val type = e.type.label
            val title = if (e.solar) "solar eclipse" else "lunar eclipse"
            if (at == null) return@map SkyEvent(e.max, title, type, major = true)
            val here = Eclipses.local(e, at)
            val time = here.best.atZone(zone).format(shortTime)
            val detail = when {
                !here.seen -> "$type, not seen here"
                e.solar && here.central -> "${type.uppercase()} HERE $time"
                e.solar -> "$type, ${(here.coverage * 100).roundToInt()}% here $time"
                here.atMax -> "$type, seen $time"
                else -> "$type, part seen"
            }
            SkyEvent(here.best, title, detail, major = true)
        }

    // -- solstices and equinoxes -----------------------------------------------------

    private fun seasons(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> {
        val south = at != null && at.latitude < 0
        val names = when {
            at == null -> listOf("march equinox", "june solstice", "sept equinox", "dec solstice")
            south -> listOf("autumn equinox", "winter solstice", "spring equinox", "summer solstice")
            else -> listOf("spring equinox", "summer solstice", "autumn equinox", "winter solstice")
        }
        return names.flatMapIndexed { i, name ->
            sunAt(i * 90.0, from, to).map { t -> SkyEvent(t, "$name ${t.atZone(zone).format(hour)}") }
        }
    }

    // -- close pairs --------------------------------------------------------------------

    private val BRIGHT = listOf(Body.VENUS, Body.MARS, Body.JUPITER, Body.SATURN)
    private val NAKED_EYE = listOf(Body.MERCURY) + BRIGHT

    private fun moonPairs(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> =
        BRIGHT.flatMap { p -> pairs(Body.MOON, p, from, to, Duration.ofHours(2), MOON_PAIR, at, zone) }

    private fun planetPairs(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> =
        NAKED_EYE.flatMapIndexed { i, a ->
            NAKED_EYE.drop(i + 1).flatMap { b -> pairs(a, b, from, to, Duration.ofDays(1), PLANET_PAIR, at, zone) }
        }

    private fun pairs(
        a: Body,
        b: Body,
        from: Instant,
        to: Instant,
        step: Duration,
        within: Double,
        at: Observer?,
        zone: ZoneId,
    ): List<SkyEvent> {
        fun sep(t: Instant) = Ephemeris.separation(Ephemeris.position(a, t).equatorial, Ephemeris.position(b, t).equatorial)
        return minima(from, to, step, ::sep).filter { sep(it) < within }.mapNotNull { t ->
            // Lost in the Sun's glare.
            val glare = listOf(a, b).filter { it.isPlanet }.minOf { abs(Ephemeris.position(it, t).elongation) }
            if (glare < 15) return@mapNotNull null
            val title = "${a.label}-${b.label} ${"%.1f".format(Locale.US, sep(t))}°"
            SkyEvent(t, title, at?.let { viewText(it, t, b, zone) })
        }
    }

    // -- oppositions and greatest elongations -----------------------------------------------------

    private fun planetsAtBest(at: Observer?, from: Instant, to: Instant, zone: ZoneId): List<SkyEvent> =
        Body.entries.filter { it.isPlanet }.flatMap { p ->
            fun elong(t: Instant) = abs(Ephemeris.position(p, t).elongation)
            minima(from, to, Duration.ofDays(1)) { -elong(it) }.mapNotNull { t ->
                val e = Ephemeris.position(p, t).elongation
                val title = when {
                    p.isOuter && abs(e) > 170 -> "${p.label} opposition"
                    p.isOuter -> return@mapNotNull null
                    e > 0 -> "${p.label} evening peak"
                    else -> "${p.label} morning peak"
                }
                SkyEvent(t, title, at?.let { viewText(it, t, p, zone) } ?: "${abs(e).roundToInt()}° from the sun")
            }
        }

    // -- helpers ---------------------------------------------------------------------------

    /**
     * Local minima of [f] in [from, to): sampled every [step], then narrowed
     * by golden-section search to about a minute.
     */
    fun minima(from: Instant, to: Instant, step: Duration, f: (Instant) -> Double): List<Instant> {
        val out = mutableListOf<Instant>()
        var a = from
        var b = from + step
        var fa = f(a)
        var fb = f(b)
        while (b < to) {
            val c = b + step
            val fc = f(c)
            if (fb <= fa && fb < fc) out += narrow(a, c, f)
            a = b; fa = fb
            b = c; fb = fc
        }
        return out
    }

    private fun narrow(from: Instant, to: Instant, f: (Instant) -> Double): Instant {
        var lo = from.toEpochMilli().toDouble()
        var hi = to.toEpochMilli().toDouble()
        val g = 0.618033988749895
        while (hi - lo > 60_000) {
            val x = hi - g * (hi - lo)
            val y = lo + g * (hi - lo)
            if (f(Instant.ofEpochMilli(x.toLong())) < f(Instant.ofEpochMilli(y.toLong()))) hi = y else lo = x
        }
        return Instant.ofEpochMilli(((lo + hi) / 2).toLong())
    }

    /**
     * The darkest-sky moment within 12 hours of [around] when [pos] is
     * highest, and where it is then. Dark means the Sun at least [sunBelow]
     * degrees down. Null when the sky never gets that dark (polar summer).
     */
    fun bestView(at: Observer, around: Instant, sunBelow: Double, pos: (Instant) -> Horizontal): Pair<Instant, Horizontal>? {
        var best: Pair<Instant, Horizontal>? = null
        var t = around - Duration.ofHours(12)
        val end = around + Duration.ofHours(12)
        while (t <= end) {
            if (Ephemeris.horizontal(Body.SUN, t, at).altitude < sunBelow) {
                val p = pos(t)
                if (best == null || p.altitude > best.second.altitude) best = t to p
            }
            t += Duration.ofMinutes(10)
        }
        return best
    }

    /** `best 7PM, 24° up SW`, or why [body] can't be seen around [t]. */
    private fun viewText(at: Observer, t: Instant, body: Body, zone: ZoneId): String {
        val view = bestView(at, t, -6.0) { Ephemeris.horizontal(body, it, at) } ?: return "no dark sky"
        val (time, h) = view
        if (h.altitude < 5) return if (abs(Ephemeris.position(body, t).elongation) < 25) "too near the sun" else "not up at night here"
        return "best ${time.atZone(zone).format(hour)}, ${h.altitude.roundToInt()}° up ${compassPoint(h.azimuth)}"
    }
}
