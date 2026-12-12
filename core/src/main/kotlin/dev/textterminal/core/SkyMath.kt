package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Where the phone is. Degrees north and east; metres above the ellipsoid. */
data class Observer(val latitude: Double, val longitude: Double, val altitudeMeters: Double = 0.0)

/** Degrees above the horizon, and clockwise from north. */
data class Horizontal(val altitude: Double, val azimuth: Double)

/** Right ascension and declination of date, in degrees. */
data class Equatorial(val ra: Double, val dec: Double)

/**
 * Low-precision positions of the Sun and Moon, good to about 0.01 and 0.3
 * degrees (Astronomical Almanac formulas), which puts rise and set times
 * within a minute or two. Everything works offline.
 */
object Astro {
    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    internal fun norm360(d: Double): Double = ((d % 360) + 360) % 360

    fun julianDate(t: Instant): Double = t.toEpochMilli() / 86_400_000.0 + 2440587.5

    /** Greenwich mean sidereal time, radians (IAU 1982, as SGP4 uses). */
    fun gmst(t: Instant): Double {
        val tut1 = (julianDate(t) - 2451545.0) / 36525.0
        var temp = -6.2e-6 * tut1 * tut1 * tut1 + 0.093104 * tut1 * tut1 +
            (876600.0 * 3600 + 8640184.812866) * tut1 + 67310.54841
        temp = rad(temp / 240.0) % (2 * Math.PI)
        return if (temp < 0) temp + 2 * Math.PI else temp
    }

    private fun obliquity(t: Instant) = 23.439 - 0.0000004 * (julianDate(t) - 2451545.0)

    /** The Sun's ecliptic longitude, degrees, and distance in AU. */
    fun sunEcliptic(t: Instant): Pair<Double, Double> {
        val n = julianDate(t) - 2451545.0
        val l = 280.460 + 0.9856474 * n
        val g = rad(357.528 + 0.9856003 * n)
        val lambda = norm360(l + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val r = 1.00014 - 0.01671 * cos(g) - 0.00014 * cos(2 * g)
        return lambda to r
    }

    fun sun(t: Instant): Equatorial = eclipticToEquatorial(sunEcliptic(t).first, 0.0, t)

    /** The Sun as a unit vector in the equatorial frame (close enough to TEME for shadows). */
    fun sunVector(t: Instant): Triple<Double, Double, Double> {
        val s = sun(t)
        val ra = rad(s.ra)
        val dec = rad(s.dec)
        return Triple(cos(dec) * cos(ra), cos(dec) * sin(ra), sin(dec))
    }

    /** The Moon's ecliptic longitude and latitude, and horizontal parallax, degrees. */
    fun moonEcliptic(t: Instant): Triple<Double, Double, Double> {
        val c = (julianDate(t) - 2451545.0) / 36525.0
        fun s(a: Double, b: Double) = sin(rad(a + b * c))
        fun k(a: Double, b: Double) = cos(rad(a + b * c))
        val lambda = 218.32 + 481267.881 * c +
            6.29 * s(135.0, 477198.87) - 1.27 * s(259.3, -413335.36) +
            0.66 * s(235.7, 890534.22) + 0.21 * s(269.9, 954397.74) -
            0.19 * s(357.5, 35999.05) - 0.11 * s(186.5, 966404.03)
        val beta = 5.13 * s(93.3, 483202.02) + 0.28 * s(228.2, 960400.89) -
            0.28 * s(318.3, 6003.15) - 0.17 * s(217.6, -407332.21)
        val parallax = 0.9508 + 0.0518 * k(135.0, 477198.87) + 0.0095 * k(259.3, -413335.36) +
            0.0078 * k(235.7, 890534.22) + 0.0028 * k(269.9, 954397.74)
        return Triple(norm360(lambda), beta, parallax)
    }

    fun moon(t: Instant): Equatorial {
        val (l, b, _) = moonEcliptic(t)
        return eclipticToEquatorial(l, b, t)
    }

    private fun eclipticToEquatorial(lambda: Double, beta: Double, t: Instant): Equatorial {
        val e = rad(obliquity(t))
        val l = rad(lambda)
        val b = rad(beta)
        val ra = atan2(sin(l) * cos(e) - tan(b) * sin(e), cos(l))
        val dec = asin(sin(b) * cos(e) + cos(b) * sin(e) * sin(l))
        return Equatorial(norm360(deg(ra)), deg(dec))
    }

    fun horizontal(eq: Equatorial, t: Instant, at: Observer): Horizontal {
        val h = gmst(t) + rad(at.longitude) - rad(eq.ra)
        val phi = rad(at.latitude)
        val dec = rad(eq.dec)
        val alt = asin(sin(phi) * sin(dec) + cos(phi) * cos(dec) * cos(h))
        val az = atan2(-cos(dec) * sin(h), sin(dec) * cos(phi) - cos(dec) * cos(h) * sin(phi))
        return Horizontal(deg(alt), norm360(deg(az)))
    }

    fun sunPosition(t: Instant, at: Observer): Horizontal = horizontal(sun(t), t, at)

    /** The Moon as seen from the surface: lower than from the Earth's centre by up to a degree. */
    fun moonPosition(t: Instant, at: Observer): Horizontal {
        val geo = horizontal(moon(t), t, at)
        val parallax = moonEcliptic(t).third
        return geo.copy(altitude = geo.altitude - parallax * cos(rad(geo.altitude)))
    }

    /** Degrees the Moon is ahead of the Sun in ecliptic longitude: 0 new, 90 first quarter, 180 full. */
    fun moonPhaseAngle(t: Instant): Double = norm360(moonEcliptic(t).first - sunEcliptic(t).first)

    /** Fraction of the Moon's disc that is lit, 0 to 1. */
    fun moonIllumination(t: Instant): Double {
        val (lm, bm, _) = moonEcliptic(t)
        val ls = sunEcliptic(t).first
        val elongation = acos(cos(rad(bm)) * cos(rad(lm - ls)))
        return (1 - cos(elongation)) / 2
    }

    /**
     * Times in [from, to) when [f] crosses [threshold]: true for rising.
     * Sampled every [step], then narrowed to a few seconds.
     */
    fun crossings(
        from: Instant,
        to: Instant,
        threshold: Double,
        step: Duration = Duration.ofMinutes(10),
        f: (Instant) -> Double,
    ): List<Pair<Instant, Boolean>> {
        val out = mutableListOf<Pair<Instant, Boolean>>()
        var a = from
        var fa = f(a) - threshold
        while (a < to) {
            val b = minOf(a + step, to)
            val fb = f(b) - threshold
            if ((fa < 0) != (fb < 0)) out += bisect(a, b, fa < 0, threshold, f) to (fa < 0)
            a = b
            fa = fb
        }
        return out
    }

    private fun bisect(start: Instant, end: Instant, rising: Boolean, threshold: Double, f: (Instant) -> Double): Instant {
        var lo = start
        var hi = end
        while (Duration.between(lo, hi).toMillis() > 1000) {
            val mid = lo.plusMillis(Duration.between(lo, hi).toMillis() / 2)
            if ((f(mid) - threshold < 0) == rising) lo = mid else hi = mid
        }
        return lo.plusMillis(Duration.between(lo, hi).toMillis() / 2)
    }
}

/** Positions of an Earth satellite as seen from the ground. */
object Topo {
    private const val WGS84_A = 6378.137
    private const val WGS84_F = 1 / 298.257223563
    private val E2 = WGS84_F * (2 - WGS84_F)

    /** The observer in Earth-fixed coordinates, km. */
    fun observerEcef(at: Observer): Triple<Double, Double, Double> {
        val lat = Math.toRadians(at.latitude)
        val lon = Math.toRadians(at.longitude)
        val n = WGS84_A / sqrt(1 - E2 * sin(lat) * sin(lat))
        val h = at.altitudeMeters / 1000
        return Triple((n + h) * cos(lat) * cos(lon), (n + h) * cos(lat) * sin(lon), (n * (1 - E2) + h) * sin(lat))
    }

    /** TEME to Earth-fixed: a turn by sidereal time (polar motion is ignored). */
    fun toEcef(s: StateVector, t: Instant): Triple<Double, Double, Double> {
        val g = Astro.gmst(t)
        return Triple(s.x * cos(g) + s.y * sin(g), -s.x * sin(g) + s.y * cos(g), s.z)
    }

    /** Elevation and azimuth of the satellite from [at]. */
    fun lookAngle(s: StateVector, t: Instant, at: Observer): Horizontal {
        val (sx, sy, sz) = toEcef(s, t)
        val (ox, oy, oz) = observerEcef(at)
        val rx = sx - ox
        val ry = sy - oy
        val rz = sz - oz
        val lat = Math.toRadians(at.latitude)
        val lon = Math.toRadians(at.longitude)
        val south = sin(lat) * cos(lon) * rx + sin(lat) * sin(lon) * ry - cos(lat) * rz
        val east = -sin(lon) * rx + cos(lon) * ry
        val up = cos(lat) * cos(lon) * rx + cos(lat) * sin(lon) * ry + sin(lat) * rz
        val range = sqrt(rx * rx + ry * ry + rz * rz)
        return Horizontal(Math.toDegrees(asin(up / range)), Astro.norm360(Math.toDegrees(atan2(east, -south))))
    }

    /** The point on the ground under the satellite, and its height in km. */
    fun subpoint(s: StateVector, t: Instant): Triple<Double, Double, Double> {
        val (x, y, z) = toEcef(s, t)
        val p = sqrt(x * x + y * y)
        val lon = Math.toDegrees(atan2(y, x))
        var lat = atan(z / (p * (1 - E2)))
        var n = WGS84_A
        repeat(5) {
            n = WGS84_A / sqrt(1 - E2 * sin(lat) * sin(lat))
            lat = atan((z + E2 * n * sin(lat)) / p)
        }
        val h = p / cos(lat) - n
        return Triple(Math.toDegrees(lat), lon, h)
    }

    /** True when the Earth hides the Sun from the satellite (cylindrical shadow). */
    fun inShadow(s: StateVector, t: Instant): Boolean {
        val (ux, uy, uz) = Astro.sunVector(t)
        val along = s.x * ux + s.y * uy + s.z * uz
        if (along > 0) return false
        val px = s.x - along * ux
        val py = s.y - along * uy
        val pz = s.z - along * uz
        return sqrt(px * px + py * py + pz * pz) < WGS84_A
    }
}

/**
 * One pass of a satellite over the observer. [visible] when it is sunlit
 * while the sky is dark (Sun 6 degrees down) at some point above 10 degrees,
 * so it can be seen by eye.
 */
data class SatPass(
    val rise: Instant,
    val peak: Instant,
    val set: Instant,
    val maxElevation: Double,
    val riseAzimuth: Double,
    val setAzimuth: Double,
    val visible: Boolean,
)

object PassPredictor {
    /**
     * Passes that start before [from] + [span] and climb at least
     * [minElevation] degrees. A pass already under way at [from] is included.
     */
    fun passes(
        sgp4: Sgp4,
        at: Observer,
        from: Instant,
        span: Duration = Duration.ofDays(2),
        minElevation: Double = 10.0,
    ): List<SatPass> {
        fun el(t: Instant) = sgp4.at(t)?.let { Topo.lookAngle(it, t, at).altitude } ?: -90.0
        val to = from + span
        val events = Astro.crossings(from - Duration.ofMinutes(15), to + Duration.ofMinutes(20), 0.0, Duration.ofSeconds(30), ::el)
        val out = mutableListOf<SatPass>()
        var i = 0
        while (i < events.size) {
            val (rise, up) = events[i]
            val set = events.getOrNull(i + 1)?.takeIf { up && !it.second }?.first
            if (!up || set == null) { i++; continue }
            i += 2
            if (set < from || rise > to) continue
            var peak = rise
            var best = -90.0
            var t = rise
            var visible = false
            while (t <= set) {
                val s = sgp4.at(t)
                if (s != null) {
                    val e = Topo.lookAngle(s, t, at).altitude
                    if (e > best) { best = e; peak = t }
                    if (e >= minElevation && !Topo.inShadow(s, t) && Astro.sunPosition(t, at).altitude < -6) visible = true
                }
                t = t.plusSeconds(10)
            }
            if (best < minElevation) continue
            fun az(time: Instant) = sgp4.at(time)?.let { Topo.lookAngle(it, time, at).azimuth } ?: 0.0
            out += SatPass(rise, peak, set, best, az(rise), az(set), visible)
        }
        return out
    }
}

/** N, NE, E... for an azimuth in degrees. */
fun compassPoint(azimuth: Double): String {
    val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return names[(((Astro.norm360(azimuth) + 22.5) / 45).toInt()) % 8]
}

