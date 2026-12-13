package dev.textterminal.core

import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A solar or lunar eclipse somewhere on Earth, from Meeus, "Astronomical Algorithms", chapter 54. */
data class Eclipse(
    val solar: Boolean,
    val type: Type,
    /** Greatest eclipse. */
    val max: Instant,
    /** Lunar only: the umbral magnitude (penumbral when it is a penumbral eclipse). */
    val magnitude: Double,
    /** Lunar only: how long before and after [max] the Moon is in the Earth's shadow (penumbra if penumbral). */
    val halfDuration: Duration,
    /** Least distance of the shadow's axis from the Earth's centre, in Earth radii; positive when it passes north. */
    val gamma: Double = 0.0,
) {
    enum class Type(val label: String) {
        TOTAL("total"), ANNULAR("annular"), HYBRID("hybrid"), PARTIAL("partial"), PENUMBRAL("penumbral")
    }
}

/** How an eclipse looks from one place. */
data class LocalEclipse(
    /** Seen at all: the Sun or Moon is up while it is happening. */
    val seen: Boolean,
    /** When it looks greatest from here (or [Eclipse.max] when not seen). */
    val best: Instant,
    /** Solar only: fraction of the Sun's diameter covered at [best]. */
    val coverage: Double = 0.0,
    /** Solar only: the Sun is fully covered (total) or ringed (annular) from here. */
    val central: Boolean = false,
    /** Lunar only: the Moon is up at greatest eclipse, not only for part of it. */
    val atMax: Boolean = false,
)

object Eclipses {
    private fun rad(d: Double) = Math.toRadians(d)

    /** Eclipses with greatest eclipse in [from, to). */
    fun between(from: Instant, to: Instant): List<Eclipse> {
        val k0 = floor(kAt(from)) - 1
        val k1 = kAt(to) + 1
        val out = mutableListOf<Eclipse>()
        var k = k0
        while (k <= k1) {
            listOf(k, k + 0.5).forEach { kk -> at(kk)?.takeIf { it.max >= from && it.max < to }?.let { out += it } }
            k += 1.0
        }
        return out.sortedBy { it.max }
    }

    /** Lunations since the new moon of 2000 Jan 6. */
    private fun kAt(t: Instant) = (Astro.julianDate(t) - 2451550.09766) / 29.530588861

    /** The eclipse at new moon k (whole) or full moon k (+0.5), or null when there is none. */
    fun at(k: Double): Eclipse? {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        val jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.000000150 * t3 + 0.00000000073 * t4
        val m = rad(2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3)
        val mp = rad(201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4)
        val f = rad(160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4)
        val om = rad(124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3)
        val e = 1 - 0.002516 * t - 0.0000074 * t2
        if (abs(sin(f)) > 0.36) return null
        val f1 = f - rad(0.02665) * sin(om)
        val a1 = rad(299.77 + 0.107408 * k - 0.009173 * t2)
        val solar = k == floor(k)
        val max = jde +
            (if (solar) -0.4075 * sin(mp) + 0.1721 * e * sin(m) else -0.4065 * sin(mp) + 0.1727 * e * sin(m)) +
            0.0161 * sin(2 * mp) - 0.0097 * sin(2 * f1) + 0.0073 * e * sin(mp - m) - 0.0050 * e * sin(mp + m) -
            0.0023 * sin(mp - 2 * f1) + 0.0021 * e * sin(2 * m) + 0.0012 * sin(mp + 2 * f1) +
            0.0006 * e * sin(2 * mp + m) - 0.0004 * sin(3 * mp) - 0.0003 * e * sin(m + 2 * f1) +
            0.0003 * sin(a1) - 0.0002 * e * sin(m - 2 * f1) - 0.0002 * e * sin(2 * mp - m) - 0.0002 * sin(om)
        val p = 0.2070 * e * sin(m) + 0.0024 * e * sin(2 * m) - 0.0392 * sin(mp) + 0.0116 * sin(2 * mp) -
            0.0073 * e * sin(mp + m) + 0.0067 * e * sin(mp - m) + 0.0118 * sin(2 * f1)
        val q = 5.2207 - 0.0048 * e * cos(m) + 0.0020 * e * cos(2 * m) - 0.3299 * cos(mp) -
            0.0060 * e * cos(mp + m) + 0.0041 * e * cos(mp - m)
        val w = abs(cos(f1))
        val gamma = (p * cos(f1) + q * sin(f1)) * (1 - 0.0048 * w)
        val u = 0.0059 + 0.0046 * e * cos(m) - 0.0182 * cos(mp) + 0.0004 * cos(2 * mp) - 0.0005 * cos(m + mp)
        val g = abs(gamma)
        // JDE is Terrestrial Time, about 69 s ahead of UTC lately.
        val instant = Instant.ofEpochMilli(((max - 2440587.5) * 86_400_000.0).toLong()).minusSeconds(69)

        if (solar) {
            if (g > 1.5433 + u) return null
            val type = when {
                g < 0.9972 && u < 0 -> Eclipse.Type.TOTAL
                g < 0.9972 && u > 0.0047 -> Eclipse.Type.ANNULAR
                g < 0.9972 -> if (u < 0.00464 * sqrt(1 - g * g)) Eclipse.Type.HYBRID else Eclipse.Type.ANNULAR
                g < 0.9972 + abs(u) -> if (u < 0) Eclipse.Type.TOTAL else Eclipse.Type.ANNULAR // not central
                else -> Eclipse.Type.PARTIAL
            }
            return Eclipse(true, type, instant, 0.0, Duration.ZERO, gamma)
        }
        val penumbral = (1.5573 + u - g) / 0.5450
        val umbral = (1.0128 - u - g) / 0.5450
        if (penumbral <= 0) return null
        val n = 0.5458 + 0.0400 * cos(mp)
        fun half(r: Double) = Duration.ofSeconds((60 / n * sqrt((r * r - g * g).coerceAtLeast(0.0)) * 60).toLong())
        return when {
            umbral >= 1 -> Eclipse(false, Eclipse.Type.TOTAL, instant, umbral, half(1.0128 - u), gamma)
            umbral > 0 -> Eclipse(false, Eclipse.Type.PARTIAL, instant, umbral, half(1.0128 - u), gamma)
            else -> Eclipse(false, Eclipse.Type.PENUMBRAL, instant, penumbral, half(1.5573 + u), gamma)
        }
    }

    /** What [eclipse] looks like from [at]. */
    fun local(eclipse: Eclipse, at: Observer): LocalEclipse {
        if (!eclipse.solar) {
            fun up(t: Instant) = Ephemeris.horizontal(Body.MOON, t, at).altitude > Ephemeris.riseAltitude(Body.MOON)
            val atMax = up(eclipse.max)
            val half = eclipse.halfDuration.seconds
            var t = -half
            var seen = atMax
            while (!seen && t <= half) {
                seen = up(eclipse.max.plusSeconds(t))
                t += 300
            }
            return LocalEclipse(seen, eclipse.max, atMax = atMax)
        }
        // Solar: step through four hours either side and find the greatest overlap of the Sun and Moon.
        val shift = moonShift(eclipse)
        var best = eclipse.max
        var bestCover = 0.0
        var central = false
        var t = eclipse.max - Duration.ofHours(4)
        val end = eclipse.max + Duration.ofHours(4)
        while (t <= end) {
            val cover = coverage(t, at, shift)
            if (cover.first > bestCover) {
                bestCover = cover.first
                best = t
                central = cover.second
            }
            t = t.plusSeconds(60)
        }
        // Then every 5 s around the best minute, so a short totality near the path's edge isn't stepped over.
        if (bestCover > 0) {
            val coarse = best
            for (s in -60L..60L step 5) {
                val tt = coarse.plusSeconds(s)
                val cover = coverage(tt, at, shift)
                if (cover.first > bestCover || (cover.second && !central)) {
                    bestCover = cover.first
                    best = tt
                    central = central || cover.second
                }
            }
        }
        return LocalEclipse(bestCover > 0, best, bestCover, central)
    }

    /** Fraction of the Sun's diameter the Moon covers from [at] at [t], and whether it is central. */
    private fun coverage(t: Instant, at: Observer, shift: Pair<Double, Double>): Pair<Double, Boolean> {
        val sunPos = Ephemeris.position(Body.SUN, t)
        val sun = Ephemeris.horizontal(sunPos, t, at)
        if (sun.altitude < Ephemeris.riseAltitude(Body.SUN)) return 0.0 to false
        val moonPos = Ephemeris.position(Body.MOON, t, shift)
        val moon = Ephemeris.horizontal(moonPos, t, at)
        val rs = Ephemeris.sunRadius(sunPos.distance)
        // The Moon is nearer from the surface than from the centre; close enough to use the centre's distance.
        val rm = Ephemeris.moonRadius(moonPos.distance)
        val s = Ephemeris.separation(sun, moon)
        if (s >= rs + rm) return 0.0 to false
        return ((rs + rm - s) / (2 * rs)).coerceAtMost(1.0) to (s <= abs(rm - rs))
    }

    /**
     * The Moon's position is good to a couple of arcminutes, which is a few
     * percent of the Sun's disc: enough to call totality wrong at the edge of
     * the path. Meeus gives the time of greatest eclipse and how far the
     * shadow passes from the Earth's centre much more exactly, so this works
     * out the nudge, in degrees of ecliptic longitude and latitude, that makes
     * our Moon pass the Sun at that time and distance.
     */
    fun moonShift(eclipse: Eclipse): Pair<Double, Double> {
        // The Moon relative to the Sun on the sky: x east, y north, degrees.
        fun rel(t: Instant): Pair<Double, Double> {
            val m = Ephemeris.position(Body.MOON, t)
            val s = Ephemeris.position(Body.SUN, t)
            val dl = ((m.lon - s.lon + 540) % 360) - 180
            return dl * cos(rad(m.lat)) to m.lat - s.lat
        }
        fun dist(t: Instant) = rel(t).let { sqrt(it.first * it.first + it.second * it.second) }
        val closest = SkyEvents.minima(eclipse.max - Duration.ofHours(3), eclipse.max + Duration.ofHours(3), Duration.ofMinutes(20), ::dist)
            .minByOrNull { abs(it.epochSecond - eclipse.max.epochSecond) } ?: return 0.0 to 0.0
        val (px, py) = rel(closest)
        val (ax, ay) = rel(closest.minusSeconds(60))
        val (bx, by) = rel(closest.plusSeconds(60))
        val vx = (bx - ax) / 120
        val vy = (by - ay) / 120
        val speed = sqrt(vx * vx + vy * vy)
        // Unit vector across the Moon's track, pointing north.
        val nx = -vy / speed
        val ny = vx / speed
        val ours = px * nx + py * ny
        val moonDist = Ephemeris.position(Body.MOON, eclipse.max).distance
        val sunDist = Ephemeris.position(Body.SUN, eclipse.max).distance
        val wanted = Math.toDegrees(asin(eclipse.gamma * Ephemeris.EARTH_RADIUS_AU * (sunDist - moonDist) / (sunDist * moonDist)))
        val late = (closest.toEpochMilli() - eclipse.max.toEpochMilli()) / 1000.0
        val dx = (wanted - ours) * nx + vx * late
        val dy = (wanted - ours) * ny + vy * late
        return dx / cos(rad(Ephemeris.position(Body.MOON, eclipse.max).lat)) to dy
    }
}
