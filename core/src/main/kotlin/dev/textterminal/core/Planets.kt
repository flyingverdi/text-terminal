package dev.textterminal.core

import java.time.Instant
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The Sun, the Moon and the planets, each with a one-letter map symbol. */
enum class Body(val label: String, val symbol: Char) {
    SUN("sun", '@'),
    MOON("moon", 'C'),
    MERCURY("mercury", 'm'),
    VENUS("venus", 'V'),
    MARS("mars", 'M'),
    JUPITER("jupiter", 'J'),
    SATURN("saturn", 'S'),
    URANUS("uranus", 'U'),
    NEPTUNE("neptune", 'N'),
    ;

    val isPlanet: Boolean get() = this != SUN && this != MOON

    /** Outside the Earth's orbit, so it can be opposite the Sun. */
    val isOuter: Boolean get() = ordinal >= MARS.ordinal
}

/**
 * Where a body is seen from the Earth's centre, equinox of date. [lon] and
 * [lat] are ecliptic; [distance] is from the Earth and [sunDistance] from the
 * Sun, both in AU. [elongation] is degrees from the Sun, positive when east of
 * it (an evening object).
 */
data class BodyPosition(
    val body: Body,
    val equatorial: Equatorial,
    val lon: Double,
    val lat: Double,
    val distance: Double,
    val sunDistance: Double,
    val elongation: Double,
    val magnitude: Double,
)

/**
 * Positions of the Sun, Moon and planets from mean orbital elements with the
 * main perturbations of the Moon, Jupiter, Saturn and Uranus, after Paul
 * Schlyter's "How to compute planetary positions". Good to a few arcminutes
 * for decades either side of 2000, which is plenty for a map and for finding
 * eclipses and close pairs. Everything works offline.
 */
object Ephemeris {
    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun n360(d: Double) = Astro.norm360(d)

    /** Days since 1999 Dec 31 0h UT, the elements' epoch. */
    private fun day(t: Instant) = Astro.julianDate(t) - 2451543.5

    private data class Elements(val n: Double, val i: Double, val w: Double, val a: Double, val e: Double, val m: Double)

    private fun elements(body: Body, d: Double): Elements = when (body) {
        Body.SUN -> Elements(0.0, 0.0, 282.9404 + 4.70935e-5 * d, 1.0, 0.016709 - 1.151e-9 * d, 356.0470 + 0.9856002585 * d)
        Body.MOON -> Elements(125.1228 - 0.0529538083 * d, 5.1454, 318.0634 + 0.1643573223 * d, 60.2666, 0.054900, 115.3654 + 13.0649929509 * d)
        Body.MERCURY -> Elements(48.3313 + 3.24587e-5 * d, 7.0047 + 5.00e-8 * d, 29.1241 + 1.01444e-5 * d, 0.387098, 0.205635 + 5.59e-10 * d, 168.6562 + 4.0923344368 * d)
        Body.VENUS -> Elements(76.6799 + 2.46590e-5 * d, 3.3946 + 2.75e-8 * d, 54.8910 + 1.38374e-5 * d, 0.723330, 0.006773 - 1.302e-9 * d, 48.0052 + 1.6021302244 * d)
        Body.MARS -> Elements(49.5574 + 2.11081e-5 * d, 1.8497 - 1.78e-8 * d, 286.5016 + 2.92961e-5 * d, 1.523688, 0.093405 + 2.516e-9 * d, 18.6021 + 0.5240207766 * d)
        Body.JUPITER -> Elements(100.4542 + 2.76854e-5 * d, 1.3030 - 1.557e-7 * d, 273.8777 + 1.64505e-5 * d, 5.20256, 0.048498 + 4.469e-9 * d, 19.8950 + 0.0830853001 * d)
        Body.SATURN -> Elements(113.6634 + 2.38980e-5 * d, 2.4886 - 1.081e-7 * d, 339.3939 + 2.97661e-5 * d, 9.55475, 0.055546 - 9.499e-9 * d, 316.9670 + 0.0334442282 * d)
        Body.URANUS -> Elements(74.0005 + 1.3978e-5 * d, 0.7733 + 1.9e-8 * d, 96.6612 + 3.0565e-5 * d, 19.18171 - 1.55e-8 * d, 0.047318 + 7.45e-9 * d, 142.5905 + 0.011725806 * d)
        Body.NEPTUNE -> Elements(131.7806 + 3.0173e-5 * d, 1.7700 - 2.55e-7 * d, 272.8461 - 6.027e-6 * d, 30.05826 + 3.313e-8 * d, 0.008606 + 2.15e-9 * d, 260.2471 + 0.005995147 * d)
    }

    private fun obliquity(d: Double) = 23.4393 - 3.563e-7 * d

    /** Ecliptic longitude, latitude (degrees) and distance from the orbit's centre body. */
    private fun orbit(el: Elements): Triple<Double, Double, Double> {
        val m = rad(n360(el.m))
        var e0 = m + el.e * sin(m) * (1 + el.e * cos(m))
        repeat(6) { e0 -= (e0 - el.e * sin(e0) - m) / (1 - el.e * cos(e0)) }
        val xv = el.a * (cos(e0) - el.e)
        val yv = el.a * sqrt(1 - el.e * el.e) * sin(e0)
        val v = atan2(yv, xv)
        val r = sqrt(xv * xv + yv * yv)
        val n = rad(el.n)
        val i = rad(el.i)
        val vw = v + rad(el.w)
        val x = r * (cos(n) * cos(vw) - sin(n) * sin(vw) * cos(i))
        val y = r * (sin(n) * cos(vw) + cos(n) * sin(vw) * cos(i))
        val z = r * sin(vw) * sin(i)
        return Triple(n360(deg(atan2(y, x))), deg(atan2(z, sqrt(x * x + y * y))), r)
    }

    /** The Sun's geometric ecliptic longitude (degrees) and distance (AU): for placing the planets. */
    private fun sunGeometric(t: Instant): Pair<Double, Double> {
        val (lon, _, r) = orbit(elements(Body.SUN, day(t)))
        return lon to r
    }

    /** The Sun's apparent ecliptic longitude (degrees, less 20" of aberration) and distance (AU). */
    fun sun(t: Instant): Pair<Double, Double> {
        val (lon, r) = sunGeometric(t)
        return n360(lon - ABERRATION / r) to r
    }

    /** The Moon's geocentric ecliptic longitude, latitude (degrees) and distance (Earth radii). */
    fun moon(t: Instant): Triple<Double, Double, Double> {
        val d = day(t)
        val moon = elements(Body.MOON, d)
        val sun = elements(Body.SUN, d)
        var (lon, lat, r) = orbit(moon)
        val ms = rad(sun.m)
        val mm = rad(moon.m)
        val ls = sun.m + sun.w
        val lm = moon.m + moon.w + moon.n
        val dd = rad(lm - ls)
        val f = rad(lm - moon.n)
        lon += -1.274 * sin(mm - 2 * dd) + 0.658 * sin(2 * dd) - 0.186 * sin(ms) -
            0.059 * sin(2 * mm - 2 * dd) - 0.057 * sin(mm - 2 * dd + ms) + 0.053 * sin(mm + 2 * dd) +
            0.046 * sin(2 * dd - ms) + 0.041 * sin(mm - ms) - 0.035 * sin(dd) - 0.031 * sin(mm + ms) -
            0.015 * sin(2 * f - 2 * dd) + 0.011 * sin(mm - 4 * dd)
        lat += -0.173 * sin(f - 2 * dd) - 0.055 * sin(mm - f - 2 * dd) - 0.046 * sin(mm + f - 2 * dd) +
            0.033 * sin(f + 2 * dd) + 0.017 * sin(2 * mm + f)
        r += -0.58 * cos(mm - 2 * dd) - 0.46 * cos(2 * dd)
        return Triple(n360(lon), lat, r)
    }

    /** A planet's heliocentric ecliptic longitude, latitude and distance (AU), perturbed. */
    private fun heliocentric(body: Body, d: Double): Triple<Double, Double, Double> {
        var (lon, lat, r) = orbit(elements(body, d))
        val mj = rad(elements(Body.JUPITER, d).m)
        val msa = rad(elements(Body.SATURN, d).m)
        val mu = rad(elements(Body.URANUS, d).m)
        fun s(x: Double, offset: Double = 0.0) = sin(x + rad(offset))
        fun c(x: Double, offset: Double = 0.0) = cos(x + rad(offset))
        when (body) {
            Body.JUPITER -> lon += -0.332 * s(2 * mj - 5 * msa, -67.6) - 0.056 * s(2 * mj - 2 * msa, 21.0) +
                0.042 * s(3 * mj - 5 * msa, 21.0) - 0.036 * s(mj - 2 * msa) + 0.022 * c(mj - msa) +
                0.023 * s(2 * mj - 3 * msa, 52.0) - 0.016 * s(mj - 5 * msa, -69.0)
            Body.SATURN -> {
                lon += 0.812 * s(2 * mj - 5 * msa, -67.6) - 0.229 * c(2 * mj - 4 * msa, -2.0) +
                    0.119 * s(mj - 2 * msa, -3.0) + 0.046 * s(2 * mj - 6 * msa, -69.0) + 0.014 * s(mj - 3 * msa, 32.0)
                lat += -0.020 * c(2 * mj - 4 * msa, -2.0) + 0.018 * s(2 * mj - 6 * msa, -49.0)
            }
            Body.URANUS -> lon += 0.040 * s(msa - 2 * mu, 6.0) + 0.035 * s(msa - 3 * mu, 33.0) - 0.015 * s(mj - mu, 20.0)
            else -> {}
        }
        return Triple(lon, lat, r)
    }

    private fun xyz(lon: Double, lat: Double, r: Double) =
        Triple(r * cos(rad(lat)) * cos(rad(lon)), r * cos(rad(lat)) * sin(rad(lon)), r * sin(rad(lat)))

    fun eclipticToEquatorial(lon: Double, lat: Double, t: Instant): Equatorial {
        val e = rad(obliquity(day(t)))
        val (x, y, z) = xyz(lon, lat, 1.0)
        val ye = y * cos(e) - z * sin(e)
        val ze = y * sin(e) + z * cos(e)
        return Equatorial(n360(deg(atan2(ye, x))), deg(atan2(ze, sqrt(x * x + ye * ye))))
    }

    /**
     * Where [body] is. [moonShift] nudges the Moon by that many degrees of
     * ecliptic longitude and latitude; [Eclipses] uses it to line the Moon up
     * with Meeus's more exact eclipse geometry.
     */
    fun position(body: Body, t: Instant, moonShift: Pair<Double, Double>? = null): BodyPosition {
        val d = day(t)
        val (sunLon, sunR) = sunGeometric(t)
        val lon: Double
        val lat: Double
        val dist: Double
        val helio: Double
        when (body) {
            Body.SUN -> { lon = n360(sunLon - ABERRATION / sunR); lat = 0.0; dist = sunR; helio = 0.0 }
            Body.MOON -> {
                val (l, b, r) = moon(t)
                lon = n360(l + (moonShift?.first ?: 0.0)); lat = b + (moonShift?.second ?: 0.0)
                dist = r * EARTH_RADIUS_AU; helio = sunR
            }
            else -> {
                val (hl, hb, hr) = heliocentric(body, d)
                val (px, py, pz) = xyz(hl, hb, hr)
                val (sx, sy, _) = xyz(sunLon, 0.0, sunR)
                val gx = px + sx
                val gy = py + sy
                lon = n360(deg(atan2(gy, gx)))
                lat = deg(atan2(pz, sqrt(gx * gx + gy * gy)))
                dist = sqrt(gx * gx + gy * gy + pz * pz)
                helio = hr
            }
        }
        val elong = if (body == Body.SUN) 0.0 else {
            val sep = deg(acos((cos(rad(lat)) * cos(rad(lon - sunLon))).coerceIn(-1.0, 1.0)))
            if (n360(lon - sunLon) < 180) sep else -sep
        }
        return BodyPosition(body, eclipticToEquatorial(lon, lat, t), lon, lat, dist, helio, elong, magnitude(body, helio, dist, sunR, elong))
    }

    /** Apparent magnitude: smaller is brighter. Saturn's rings are taken as average. */
    private fun magnitude(body: Body, r: Double, dist: Double, sunR: Double, elong: Double): Double {
        if (body == Body.SUN) return -26.7
        // Phase angle: the Sun-body-Earth angle. The Moon is so close that it is 180 less the elongation.
        val fv = if (body == Body.MOON) 180 - abs(elong) else deg(acos(((r * r + dist * dist - sunR * sunR) / (2 * r * dist)).coerceIn(-1.0, 1.0)))
        val rr = 5 * log10(r * dist)
        return when (body) {
            Body.MOON -> -12.73 + 0.026 * fv + 4e-9 * fv.pow(4)
            Body.MERCURY -> -0.36 + rr + 0.027 * fv + 2.2e-13 * fv.pow(6)
            Body.VENUS -> -4.34 + rr + 0.013 * fv + 4.2e-7 * fv.pow(3)
            Body.MARS -> -1.51 + rr + 0.016 * fv
            Body.JUPITER -> -9.25 + rr + 0.014 * fv
            Body.SATURN -> -9.0 + rr + 0.044 * fv - 0.7
            Body.URANUS -> -7.15 + rr + 0.001 * fv
            Body.NEPTUNE -> -6.90 + rr + 0.001 * fv
            Body.SUN -> -26.7
        }
    }

    /**
     * Altitude and azimuth from [at]. The Moon is lowered by its parallax
     * (up to a degree), which matters for eclipses and close pairs.
     */
    fun horizontal(body: Body, t: Instant, at: Observer): Horizontal = horizontal(position(body, t), t, at)

    fun horizontal(p: BodyPosition, t: Instant, at: Observer): Horizontal {
        val geo = Astro.horizontal(p.equatorial, t, at)
        val parallax = deg(asin(EARTH_RADIUS_AU / p.distance))
        return geo.copy(altitude = geo.altitude - parallax * cos(rad(geo.altitude)))
    }

    /** Angle between two directions on the sky, degrees. */
    fun separation(a: Equatorial, b: Equatorial): Double = angle(a.ra, a.dec, b.ra, b.dec)

    fun separation(a: Horizontal, b: Horizontal): Double = angle(a.azimuth, a.altitude, b.azimuth, b.altitude)

    private fun angle(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
        val c = sin(rad(lat1)) * sin(rad(lat2)) + cos(rad(lat1)) * cos(rad(lat2)) * cos(rad(lon1 - lon2))
        // Haversine near zero, where acos loses precision.
        if (c > 0.9999) {
            val h = sin(rad(lat2 - lat1) / 2).pow(2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(rad(lon2 - lon1) / 2).pow(2)
            return deg(2 * asin(sqrt(h)))
        }
        return deg(acos(c.coerceIn(-1.0, 1.0)))
    }

    /** Apparent radius in degrees, from the distance in AU. */
    fun sunRadius(dist: Double) = 0.2666 / dist
    fun moonRadius(dist: Double) = deg(asin(MOON_RADIUS_KM / (dist * AU_KM)))

    /** Altitude at which a body's top touches the horizon (refraction, and the Sun's and Moon's discs). */
    fun riseAltitude(body: Body): Double = when (body) {
        Body.SUN, Body.MOON -> -0.833
        else -> -0.567
    }

    /** Annual aberration at 1 AU, degrees. */
    private const val ABERRATION = 0.005691
    const val AU_KM = 149_597_870.7
    const val EARTH_RADIUS_AU = 6378.14 / AU_KM
    const val MOON_RADIUS_KM = 1737.4
}
