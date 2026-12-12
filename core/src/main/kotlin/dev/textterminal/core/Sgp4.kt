package dev.textterminal.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A NORAD two-line element set: the orbit of one satellite at [epoch], as
 * published by CelesTrak. Only what SGP4 needs is kept.
 */
data class Tle(
    val name: String,
    val catalogNumber: Int,
    val epoch: Instant,
    /** Drag term, per Earth radius. */
    val bstar: Double,
    /** Radians. */
    val inclination: Double,
    val raan: Double,
    val eccentricity: Double,
    val argPerigee: Double,
    val meanAnomaly: Double,
    /** Revolutions per day. */
    val meanMotion: Double,
) {
    companion object {
        /**
         * Reads the first satellite in [text]: an optional name line, then
         * lines 1 and 2. Null if there is none or it is malformed.
         */
        fun parse(text: String): Tle? {
            val lines = text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            val i = lines.indexOfFirst { it.startsWith("1 ") }
            if (i < 0 || i + 1 >= lines.size || !lines[i + 1].startsWith("2 ")) return null
            val name = lines.getOrNull(i - 1)?.trim()?.removePrefix("0 ") ?: "satellite"
            return runCatching { fromLines(name, lines[i], lines[i + 1]) }.getOrNull()
        }

        private fun fromLines(name: String, l1: String, l2: String): Tle {
            require(l1.length >= 64 && l2.length >= 63)
            val yy = l1.substring(18, 20).trim().toInt()
            val year = if (yy < 57) 2000 + yy else 1900 + yy
            val day = l1.substring(20, 32).trim().toDouble()
            val start = LocalDate.of(year, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC)
            val epoch = start.plusNanos(((day - 1) * 86_400e9).toLong())
            return Tle(
                name = name,
                catalogNumber = l2.substring(2, 7).trim().toInt(),
                epoch = epoch,
                bstar = exponent(l1.substring(53, 61)),
                inclination = Math.toRadians(l2.substring(8, 16).trim().toDouble()),
                raan = Math.toRadians(l2.substring(17, 25).trim().toDouble()),
                eccentricity = ("0." + l2.substring(26, 33).trim()).toDouble(),
                argPerigee = Math.toRadians(l2.substring(34, 42).trim().toDouble()),
                meanAnomaly = Math.toRadians(l2.substring(43, 51).trim().toDouble()),
                meanMotion = l2.substring(52, 63).trim().toDouble(),
            )
        }

        /** TLE "assumed decimal" notation: ` 28098-4` is 0.28098e-4. */
        private fun exponent(field: String): Double {
            val s = field.trim()
            if (s.isEmpty()) return 0.0
            val sign = if (s.startsWith("-")) -1.0 else 1.0
            val body = s.trimStart('-', '+')
            val cut = body.indexOfLast { it == '-' || it == '+' }
            if (cut <= 0) return sign * ("0.$body").toDouble()
            val mantissa = ("0." + body.substring(0, cut)).toDouble()
            val exp = body.substring(cut).toInt()
            return sign * mantissa * 10.0.pow(exp)
        }
    }
}

/** A position (km) and velocity (km/s) in the TEME frame SGP4 works in. */
data class StateVector(val x: Double, val y: Double, val z: Double, val vx: Double, val vy: Double, val vz: Double) {
    val radius: Double get() = sqrt(x * x + y * y + z * z)
    val speed: Double get() = sqrt(vx * vx + vy * vy + vz * vz)
}

/**
 * SGP4, the propagator NORAD element sets are made for, after Vallado et al.,
 * "Revisiting Spacetrack Report #3" (2006), with WGS-72 constants. Only the
 * near-Earth branch is here (periods under 225 minutes), which covers the ISS
 * and other low orbits; deep-space orbits are refused.
 */
class Sgp4(val tle: Tle) {
    private val ecco = tle.eccentricity
    private val inclo = tle.inclination
    private val nodeo = tle.raan
    private val argpo = tle.argPerigee
    private val mo = tle.meanAnomaly
    private val bstar = tle.bstar

    private val no: Double
    private val isimp: Boolean
    private val aycof: Double
    private val con41: Double
    private val cc1: Double
    private val cc4: Double
    private val cc5: Double
    private val d2: Double
    private val d3: Double
    private val d4: Double
    private val delmo: Double
    private val eta: Double
    private val argpdot: Double
    private val omgcof: Double
    private val sinmao: Double
    private val t2cof: Double
    private val t3cof: Double
    private val t4cof: Double
    private val t5cof: Double
    private val x1mth2: Double
    private val x7thm1: Double
    private val mdot: Double
    private val nodedot: Double
    private val xlcof: Double
    private val xmcof: Double
    private val nodecf: Double

    init {
        val noKozai = tle.meanMotion * 2 * Math.PI / 1440.0
        require(2 * Math.PI / noKozai < 225.0) { "deep-space orbit" }
        require(ecco in 0.0..<1.0)

        // initl: recover the original mean motion and semi-major axis.
        val eccsq = ecco * ecco
        val omeosq = 1 - eccsq
        val rteosq = sqrt(omeosq)
        val cosio = cos(inclo)
        val cosio2 = cosio * cosio
        val ak = (XKE / noKozai).pow(2.0 / 3.0)
        val d1 = 0.75 * J2 * (3 * cosio2 - 1) / (rteosq * omeosq)
        var del = d1 / (ak * ak)
        val adel = ak * (1 - del * del - del * (1.0 / 3.0 + 134 * del * del / 81))
        del = d1 / (adel * adel)
        no = noKozai / (1 + del)
        val ao = (XKE / no).pow(2.0 / 3.0)
        val sinio = sin(inclo)
        val po = ao * omeosq
        val con42 = 1 - 5 * cosio2
        con41 = -con42 - cosio2 - cosio2
        val posq = po * po
        val rp = ao * (1 - ecco)

        isimp = rp < 220.0 / RE + 1
        var sfour = 78.0 / RE + 1
        var qzms24 = ((120.0 - 78.0) / RE).pow(4)
        val perige = (rp - 1) * RE
        if (perige < 156) {
            sfour = if (perige < 98) 20.0 else perige - 78
            qzms24 = ((120 - sfour) / RE).pow(4)
            sfour = sfour / RE + 1
        }
        val pinvsq = 1 / posq
        val tsi = 1 / (ao - sfour)
        eta = ao * ecco * tsi
        val etasq = eta * eta
        val eeta = ecco * eta
        val psisq = abs(1 - etasq)
        val coef = qzms24 * tsi.pow(4)
        val coef1 = coef / psisq.pow(3.5)
        val cc2 = coef1 * no * (
            ao * (1 + 1.5 * etasq + eeta * (4 + etasq)) +
                0.375 * J2 * tsi / psisq * con41 * (8 + 3 * etasq * (8 + etasq))
            )
        cc1 = bstar * cc2
        val cc3 = if (ecco > 1e-4) -2 * coef * tsi * J3OJ2 * no * sinio / ecco else 0.0
        x1mth2 = 1 - cosio2
        cc4 = 2 * no * coef1 * ao * omeosq * (
            eta * (2 + 0.5 * etasq) + ecco * (0.5 + 2 * etasq) -
                J2 * tsi / (ao * psisq) * (
                    -3 * con41 * (1 - 2 * eeta + etasq * (1.5 - 0.5 * eeta)) +
                        0.75 * x1mth2 * (2 * etasq - eeta * (1 + etasq)) * cos(2 * argpo)
                    )
            )
        cc5 = 2 * coef1 * ao * omeosq * (1 + 2.75 * (etasq + eeta) + eeta * etasq)
        val cosio4 = cosio2 * cosio2
        val temp1 = 1.5 * J2 * pinvsq * no
        val temp2 = 0.5 * temp1 * J2 * pinvsq
        val temp3 = -0.46875 * J4 * pinvsq * pinvsq * no
        mdot = no + 0.5 * temp1 * rteosq * con41 + 0.0625 * temp2 * rteosq * (13 - 78 * cosio2 + 137 * cosio4)
        argpdot = -0.5 * temp1 * con42 + 0.0625 * temp2 * (7 - 114 * cosio2 + 395 * cosio4) +
            temp3 * (3 - 36 * cosio2 + 49 * cosio4)
        val xhdot1 = -temp1 * cosio
        nodedot = xhdot1 + (0.5 * temp2 * (4 - 19 * cosio2) + 2 * temp3 * (3 - 7 * cosio2)) * cosio
        omgcof = bstar * cc3 * cos(argpo)
        xmcof = if (ecco > 1e-4) -2.0 / 3.0 * coef * bstar / eeta else 0.0
        nodecf = 3.5 * omeosq * xhdot1 * cc1
        t2cof = 1.5 * cc1
        val denom = if (abs(cosio + 1) > 1.5e-12) 1 + cosio else 1.5e-12
        xlcof = -0.25 * J3OJ2 * sinio * (3 + 5 * cosio) / denom
        aycof = -0.5 * J3OJ2 * sinio
        delmo = (1 + eta * cos(mo)).pow(3)
        sinmao = sin(mo)
        x7thm1 = 7 * cosio2 - 1
        if (!isimp) {
            val cc1sq = cc1 * cc1
            d2 = 4 * ao * tsi * cc1sq
            val temp = d2 * tsi * cc1 / 3
            d3 = (17 * ao + sfour) * temp
            d4 = 0.5 * temp * ao * tsi * (221 * ao + 31 * sfour) * cc1
            t3cof = d2 + 2 * cc1sq
            t4cof = 0.25 * (3 * d3 + cc1 * (12 * d2 + 10 * cc1sq))
            t5cof = 0.2 * (3 * d4 + 12 * cc1 * d3 + 6 * d2 * d2 + 15 * cc1sq * (2 * d2 + cc1sq))
        } else {
            d2 = 0.0; d3 = 0.0; d4 = 0.0; t3cof = 0.0; t4cof = 0.0; t5cof = 0.0
        }
    }

    /** Where the satellite is at [time]. Null once the orbit has decayed. */
    fun at(time: Instant): StateVector? =
        propagate((time.toEpochMilli() - tle.epoch.toEpochMilli()) / 60_000.0)

    /** Position [minutes] after the element set's epoch. */
    fun propagate(minutes: Double): StateVector? {
        val t = minutes
        val xmdf = mo + mdot * t
        val argpdf = argpo + argpdot * t
        val nodedf = nodeo + nodedot * t
        var argpm = argpdf
        var mm = xmdf
        val t2 = t * t
        var nodem = nodedf + nodecf * t2
        var tempa = 1 - cc1 * t
        var tempe = bstar * cc4 * t
        var templ = t2cof * t2
        if (!isimp) {
            val delomg = omgcof * t
            val delm = xmcof * ((1 + eta * cos(xmdf)).pow(3) - delmo)
            val temp = delomg + delm
            mm = xmdf + temp
            argpm = argpdf - temp
            val t3 = t2 * t
            val t4 = t3 * t
            tempa = tempa - d2 * t2 - d3 * t3 - d4 * t4
            tempe += bstar * cc5 * (sin(mm) - sinmao)
            templ += t3cof * t3 + t4 * (t4cof + t * t5cof)
        }
        val am = (XKE / no).pow(2.0 / 3.0) * tempa * tempa
        if (am < 0.95) return null
        val nm = XKE / am.pow(1.5)
        var em = ecco - tempe
        if (em >= 1.0 || em < -0.001) return null
        if (em < 1e-6) em = 1e-6
        mm += no * templ
        var xlm = mm + argpm + nodem
        nodem = mod2pi(nodem)
        argpm = mod2pi(argpm)
        xlm = mod2pi(xlm)
        mm = mod2pi(xlm - argpm - nodem)

        val sinip = sin(inclo)
        val cosip = cos(inclo)
        val axnl = em * cos(argpm)
        var temp = 1 / (am * (1 - em * em))
        val aynl = em * sin(argpm) + temp * aycof
        val xl = mm + argpm + nodem + temp * xlcof * axnl

        // Kepler's equation, for the eccentric longitude.
        val u = mod2pi(xl - nodem)
        var eo1 = u
        var tem5 = 9999.9
        var ktr = 1
        var sineo1 = 0.0
        var coseo1 = 0.0
        while (abs(tem5) >= 1e-12 && ktr <= 10) {
            sineo1 = sin(eo1)
            coseo1 = cos(eo1)
            tem5 = 1 - coseo1 * axnl - sineo1 * aynl
            tem5 = (u - aynl * coseo1 + axnl * sineo1 - eo1) / tem5
            if (abs(tem5) >= 0.95) tem5 = if (tem5 > 0) 0.95 else -0.95
            eo1 += tem5
            ktr++
        }

        // Short-period periodics.
        val ecose = axnl * coseo1 + aynl * sineo1
        val esine = axnl * sineo1 - aynl * coseo1
        val el2 = axnl * axnl + aynl * aynl
        val pl = am * (1 - el2)
        if (pl < 0) return null
        val rl = am * (1 - ecose)
        val rdotl = sqrt(am) * esine / rl
        val rvdotl = sqrt(pl) / rl
        val betal = sqrt(1 - el2)
        temp = esine / (1 + betal)
        val sinu = am / rl * (sineo1 - aynl - axnl * temp)
        val cosu = am / rl * (coseo1 - axnl + aynl * temp)
        var su = atan2(sinu, cosu)
        val sin2u = (cosu + cosu) * sinu
        val cos2u = 1 - 2 * sinu * sinu
        temp = 1 / pl
        val temp1 = 0.5 * J2 * temp
        val temp2 = temp1 * temp

        val mrt = rl * (1 - 1.5 * temp2 * betal * con41) + 0.5 * temp1 * x1mth2 * cos2u
        if (mrt < 1) return null
        su -= 0.25 * temp2 * x7thm1 * sin2u
        val xnode = nodem + 1.5 * temp2 * cosip * sin2u
        val xinc = inclo + 1.5 * temp2 * cosip * sinip * cos2u
        val mvt = rdotl - nm * temp1 * x1mth2 * sin2u / XKE
        val rvdot = rvdotl + nm * temp1 * (x1mth2 * cos2u + 1.5 * con41) / XKE

        val sinsu = sin(su)
        val cossu = cos(su)
        val snod = sin(xnode)
        val cnod = cos(xnode)
        val sini = sin(xinc)
        val cosi = cos(xinc)
        val xmx = -snod * cosi
        val xmy = cnod * cosi
        val ux = xmx * sinsu + cnod * cossu
        val uy = xmy * sinsu + snod * cossu
        val uz = sini * sinsu
        val vx = xmx * cossu - cnod * sinsu
        val vy = xmy * cossu - snod * sinsu
        val vz = sini * cossu
        val v = RE * XKE / 60.0
        return StateVector(
            mrt * ux * RE, mrt * uy * RE, mrt * uz * RE,
            (mvt * ux + rvdot * vx) * v, (mvt * uy + rvdot * vy) * v, (mvt * uz + rvdot * vz) * v,
        )
    }

    companion object {
        // WGS-72, which the element sets are fitted with.
        const val RE = 6378.135
        private const val MU = 398600.8
        private val XKE = 60.0 / sqrt(RE * RE * RE / MU)
        private const val J2 = 0.001082616
        private const val J3 = -0.00000253881
        private const val J4 = -0.00000165597
        private const val J3OJ2 = J3 / J2

        private fun mod2pi(x: Double): Double {
            val r = x % (2 * Math.PI)
            return if (r < 0) r + 2 * Math.PI else r
        }
    }
}
