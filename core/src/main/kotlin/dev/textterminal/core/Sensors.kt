package dev.textterminal.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Sensor Viewer (`sensors`): the phone's motion and environment sensors,
 * live, as terminal text. The app fills a [SensorSnapshot] from Android's
 * SensorManager; [SensorFormat] turns it into lines. Keeping the maths and
 * the layout here means they are tested without a phone.
 */
enum class SensorKind(
    val title: String,
    val unit: String,
    /** Smallest span a sparkline is stretched to, so noise doesn't fill it. */
    val minSpan: Double,
) {
    ACCEL("accel", "m/s2", 1.0),

    /** Android reports rad/s; shown in deg/s, which reads more easily. */
    GYRO("gyro", "deg/s", 10.0),
    MAG("mag", "uT", 4.0),
    PRESSURE("baro", "hPa", 0.3),

    /** Lux, sparklined on a log scale (see [SensorFormat.lightSpark]). */
    LIGHT("light", "lux", 0.5),
    PROXIMITY("prox", "cm", 1.0),
    ;

    /** Android's raw values in the units shown on screen. */
    fun toDisplay(raw: List<Double>): List<Double> =
        if (this == GYRO) raw.map { Math.toDegrees(it) } else raw
}

/** The screen's tabs. `sensors <name>` opens on one. */
enum class SensorSection(val title: String, val names: List<String>) {
    LEVEL("lvl", listOf("lvl", "level", "bubble", "tilt")),
    MOTION("imu", listOf("imu", "motion", "accel", "accelerometer", "gyro", "gyroscope")),
    MAG("mag", listOf("mag", "magnetometer", "compass", "heading")),
    ENV("env", listOf("env", "baro", "barometer", "pressure", "light", "lux", "prox", "proximity")),
    ;

    companion object {
        fun named(word: String): SensorSection? = entries.firstOrNull { word.lowercase() in it.names }
    }
}

/**
 * One sensor. [available] is false when the phone has no such sensor;
 * [values] is empty until the first reading. [history] holds recent
 * readings, oldest first, for the sparklines. Values are in display units
 * (see [SensorKind.toDisplay]).
 */
data class SensorState(
    val kind: SensorKind,
    val available: Boolean = true,
    /** The chip's name, such as `BMI260 Accelerometer`. */
    val name: String? = null,
    val values: List<Double> = emptyList(),
    val history: List<List<Double>> = emptyList(),
    /** Proximity's "far" reading; other sensors don't use it. */
    val maxRange: Double? = null,
) {
    /**
     * With a new raw reading. It joins [history] only when [record] is true,
     * so the app can update the numbers often but the sparklines at a steady
     * pace.
     */
    fun withReading(raw: List<Double>, record: Boolean = true): SensorState {
        val shown = kind.toDisplay(raw)
        return copy(
            values = shown,
            history = if (record) (history + listOf(shown)).takeLast(SensorFormat.SPARK_WIDTH) else history,
        )
    }
}

/** Every sensor, by kind. A kind that is missing hasn't reported yet. */
data class SensorSnapshot(val sensors: Map<SensorKind, SensorState> = emptyMap()) {
    operator fun get(kind: SensorKind): SensorState? = sensors[kind]
}

enum class SensorTint { GREEN, YELLOW, ORANGE, RED, CYAN, BRIGHT }

/** Colours characters [start] until [end] of a line. */
data class SensorSpan(val start: Int, val end: Int, val tint: SensorTint)

data class SensorLine(val text: String, val kind: Kind, val spans: List<SensorSpan> = emptyList()) {
    enum class Kind { HEADER, STAT, ROW, DIM, PROBLEM }
}

/** Phone tilt read from gravity. */
data class Tilt(
    /** True when the phone lies flat enough (screen up or down) for the bubble. */
    val flat: Boolean,
    /** Flat: degrees the right edge is raised. Upright: degrees off true vertical. */
    val x: Double,
    /** Flat: degrees the top edge is raised. Upright: unused (0). */
    val y: Double,
) {
    val level: Boolean get() = abs(x) < SensorFormat.LEVEL_DEGREES && abs(y) < SensorFormat.LEVEL_DEGREES
}

object SensorFormat {
    /** Every line fits the Jelly Star's screen at 12sp, like `sigview`. */
    const val WIDTH = 28

    /** Readings in each sparkline. */
    const val SPARK_WIDTH = 16

    /** Low to high; ASCII only, since the phone's monospace font lacks block characters. */
    const val SPARK = "_.:-=+*#"

    /** Within this many degrees counts as level. */
    const val LEVEL_DEGREES = 1.0

    /** Tilt at which the bubble reaches the ring or the tube's end. */
    const val LEVEL_FULL_SCALE = 10.0

    /** Bubble ring: half height in lines, half width in characters (characters are about twice as tall as wide). */
    const val RING_RY = 4
    const val RING_RX = 9

    const val STANDARD_PRESSURE = 1013.25

    fun lines(s: SensorSnapshot, sections: Set<SensorSection> = SensorSection.entries.toSet()): List<SensorLine> =
        SensorSection.entries.filter { it in sections }.mapIndexed { i, section ->
            val body = when (section) {
                SensorSection.LEVEL -> level(s[SensorKind.ACCEL])
                SensorSection.MOTION -> axes(s[SensorKind.ACCEL], "|a|") + listOf(BLANK) + axes(s[SensorKind.GYRO], "|w|")
                SensorSection.MAG -> compass(s[SensorKind.MAG], s[SensorKind.ACCEL])
                SensorSection.ENV -> pressure(s[SensorKind.PRESSURE]) + listOf(BLANK) + light(s[SensorKind.LIGHT]) +
                    listOf(BLANK) + proximity(s[SensorKind.PROXIMITY])
            }
            if (i == 0) body else listOf(BLANK) + body
        }.flatten()

    private val BLANK = SensorLine("", SensorLine.Kind.DIM)

    /** `-- accel m/s2 --------------` filling [WIDTH]. */
    fun header(title: String, detail: String = ""): SensorLine {
        val head = "-- $title${if (detail.isEmpty()) "" else " $detail"} "
        return SensorLine(head.padEnd(WIDTH, '-').take(WIDTH), SensorLine.Kind.HEADER)
    }

    private fun fit(text: String) = text.take(WIDTH)
    private fun dim(text: String) = SensorLine(fit(text), SensorLine.Kind.DIM)
    private fun stat(text: String, spans: List<SensorSpan> = emptyList()) = SensorLine(fit(text), SensorLine.Kind.STAT, spans)

    /** Header plus a reason when there is nothing to show yet; null once there are values. */
    private fun missing(state: SensorState?, title: String, detail: String = ""): List<SensorLine>? = when {
        state == null -> listOf(header(title, detail), dim("  waiting..."))
        !state.available -> listOf(header(title, detail), SensorLine("  not on this phone", SensorLine.Kind.PROBLEM))
        state.values.isEmpty() -> listOf(header(title, detail), dim("  waiting..."))
        else -> null
    }

    /** The chip's name, dim, under the header. */
    private fun chip(state: SensorState): List<SensorLine> = listOfNotNull(state.name?.let { dim("  $it") })

    // -- numbers -----------------------------------------------------------

    /** [v] in exactly [width] characters with a sign, using as many decimals as fit (at most 2). */
    fun signed(v: Double, width: Int = 7): String {
        for (decimals in 2 downTo 0) {
            val s = "%+.${decimals}f".format(v).let { if (it == "-0" || it.matches(Regex("-0\\.0+"))) it.replaceFirst('-', '+') else it }
            if (s.length <= width) return s.padStart(width)
        }
        return (if (v < 0) "-" else "+").padEnd(width, '9')
    }

    private fun fmt1(v: Double) = "%.1f".format(v)

    // -- sparklines --------------------------------------------------------

    /**
     * [values] as one character each, low to high across [SPARK]. The scale
     * covers the values' range, stretched to at least [minSpan] around its
     * middle so a still phone draws a flat line rather than amplified noise.
     */
    fun sparkline(values: List<Double>, minSpan: Double): String {
        if (values.isEmpty()) return ""
        val lo = values.min()
        val hi = values.max()
        val mid = (lo + hi) / 2
        val stretched = hi - lo < minSpan
        val span = if (stretched) minSpan else hi - lo
        // When stretched, put the middle in the centre of a step, so noise around it draws one character.
        val low = if (stretched) mid - span * (SPARK.length / 2 - 0.5) / SPARK.length else lo
        return values.joinToString("") { v ->
            val f = (v - low) / span
            SPARK[(f * SPARK.length).toInt().coerceIn(0, SPARK.length - 1)].toString()
        }
    }

    /** Lux on a log scale: 1 lux is one step of the scale per factor of ten. */
    fun lightSpark(lux: List<Double>): String = sparkline(lux.map { log10(it.coerceAtLeast(1.0)) }, SensorKind.LIGHT.minSpan)

    private fun sparkSpan(start: Int, spark: String) =
        if (spark.isEmpty()) emptyList() else listOf(SensorSpan(start, start + spark.length, SensorTint.CYAN))

    /** `  x   +0.12 ________--==++##`: a label, a value and its sparkline. */
    private fun valueLine(label: String, value: Double, history: List<Double>, minSpan: Double, kind: SensorLine.Kind): SensorLine {
        val head = "  ${label.padEnd(3)} ${signed(value)} "
        val spark = sparkline(history, minSpan)
        return SensorLine(fit(head + spark), kind, sparkSpan(head.length, spark))
    }

    fun magnitude(v: List<Double>): Double = sqrt(v.sumOf { it * it })

    // -- three-axis sensors ------------------------------------------------

    /** x, y and z with sparklines, then the overall size ([total], such as `|a|`). */
    fun axes(state: SensorState?, total: String): List<SensorLine> {
        val kind = state?.kind
        val title = kind?.title ?: "?"
        missing(state, title, kind?.unit ?: "")?.let { return it }
        state!!
        val out = mutableListOf(header(title, state.kind.unit))
        out += chip(state)
        listOf("x", "y", "z").forEachIndexed { i, axis ->
            val v = state.values.getOrNull(i) ?: return@forEachIndexed
            out += valueLine(axis, v, state.history.mapNotNull { it.getOrNull(i) }, state.kind.minSpan, SensorLine.Kind.ROW)
        }
        out += valueLine(total, magnitude(state.values), state.history.map(::magnitude), state.kind.minSpan, SensorLine.Kind.STAT)
        return out
    }

    // -- bubble level ------------------------------------------------------

    /**
     * Tilt from gravity [g] (x right, y up the screen, z out of it). Flat
     * when z carries most of gravity: then x and y are how far the right and
     * top edges are raised. Upright: x is how far the phone leans from the
     * nearest upright or sideways position, for levelling a picture frame.
     */
    fun tilt(g: List<Double>): Tilt {
        val (ax, ay, az) = Triple(g.getOrElse(0) { 0.0 }, g.getOrElse(1) { 0.0 }, g.getOrElse(2) { 0.0 })
        val flat = abs(az) >= sqrt(ax * ax + ay * ay)
        if (flat) {
            return Tilt(true, Math.toDegrees(atan2(ax, abs(az))), Math.toDegrees(atan2(ay, abs(az))))
        }
        val angle = Math.toDegrees(atan2(ax, ay))
        val snapped = (angle / 90).roundToInt() * 90.0
        return Tilt(false, angle - snapped, 0.0)
    }

    /**
     * The bubble in its ring, as on a real level: the bubble floats to the
     * raised side. `+` marks the centre and `O` the bubble, which turns green
     * when level.
     */
    fun bubble(t: Tilt): List<SensorLine> {
        val w = RING_RX * 2 + 1
        val h = RING_RY * 2 + 1
        val grid = Array(h) { CharArray(w) { ' ' } }
        for (row in 0 until h) {
            for (col in 0 until w) {
                val dx = (col - RING_RX).toDouble() / RING_RX
                val dy = (row - RING_RY).toDouble() / RING_RY
                val r = sqrt(dx * dx + dy * dy)
                if (abs(r - 1) < 0.12) grid[row][col] = '.'
            }
        }
        grid[RING_RY][RING_RX] = '+'
        // Raised right edge (x > 0) sends the bubble right; raised top (y > 0) sends it up.
        var bx = t.x / LEVEL_FULL_SCALE
        var by = -t.y / LEVEL_FULL_SCALE
        val r = sqrt(bx * bx + by * by)
        if (r > 1) {
            bx /= r
            by /= r
        }
        val col = RING_RX + (bx * RING_RX).roundToInt()
        val row = RING_RY + (by * RING_RY).roundToInt()
        grid[row][col] = 'O'
        val pad = (WIDTH - w) / 2
        val tint = if (t.level) SensorTint.GREEN else SensorTint.YELLOW
        return grid.mapIndexed { i, chars ->
            val text = " ".repeat(pad) + String(chars)
            SensorLine(text.trimEnd(), SensorLine.Kind.ROW, if (i == row) listOf(SensorSpan(pad + col, pad + col + 1, tint)) else emptyList())
        }
    }

    /** A spirit-level tube, `[--------O|---------]`, for the phone held upright. */
    fun tube(t: Tilt): SensorLine {
        val inner = 21
        val centre = inner / 2
        val chars = CharArray(inner) { '-' }
        chars[centre] = '|'
        val pos = centre + (t.x / LEVEL_FULL_SCALE * centre).roundToInt().coerceIn(-centre, centre)
        chars[pos] = 'O'
        val pad = (WIDTH - inner - 2) / 2
        val text = " ".repeat(pad) + "[" + String(chars) + "]"
        val tint = if (t.level) SensorTint.GREEN else SensorTint.YELLOW
        return SensorLine(text, SensorLine.Kind.ROW, listOf(SensorSpan(pad + 1 + pos, pad + 2 + pos, tint)))
    }

    fun level(accel: SensorState?): List<SensorLine> {
        missing(accel, "level")?.let { return it }
        val t = tilt(accel!!.values)
        val verdict = if (t.level) "LEVEL" else ""
        val out = mutableListOf(header("level", if (t.flat) "flat" else "upright"))
        val tint = listOf(SensorSpan(22, 27, SensorTint.GREEN)).takeIf { t.level }.orEmpty()
        if (t.flat) {
            out += bubble(t)
            out += stat("  x${signed(t.x, 6)}°  y${signed(t.y, 6)}°".padEnd(22) + verdict, tint)
        } else {
            out += dim("")
            out += tube(t)
            out += dim("")
            out += stat("  tilt${signed(t.x, 6)}°".padEnd(22) + verdict, tint)
            out += dim("  lay flat for the bubble")
        }
        return out
    }

    // -- compass -----------------------------------------------------------

    /**
     * Compass heading in degrees (0 north, 90 east) from gravity [g] and the
     * magnetic field [m], both in phone axes, the way Android's
     * getRotationMatrix and getOrientation do it. Magnetic, not true, north.
     * Null when the two are parallel (no usable direction).
     */
    fun heading(g: List<Double>, m: List<Double>): Double? {
        if (g.size < 3 || m.size < 3) return null
        val h = cross(m, g)
        val hn = magnitude(h)
        val gn = magnitude(g)
        if (hn < 1e-6 || gn < 1e-6) return null
        val hu = h.map { it / hn }
        val gu = g.map { it / gn }
        val mu = cross(gu, hu)
        val deg = Math.toDegrees(atan2(hu[1], mu[1]))
        return (deg + 360) % 360
    }

    private fun cross(a: List<Double>, b: List<Double>) = listOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun point(deg: Double): String = POINTS[((deg / 45).roundToInt() % 8 + 8) % 8]

    /** Degrees per character on the compass tape. */
    const val TAPE_STEP = 5

    /**
     * A strip of the horizon centred on [deg]: N, E, S and W at the cardinal
     * points, `+` between them, `.` every 15 degrees.
     */
    fun tape(deg: Double): String {
        val centre = WIDTH / 2
        val start = deg.roundToInt() - centre * TAPE_STEP
        return String(
            CharArray(WIDTH) { i ->
                val b = ((start + i * TAPE_STEP) % 360 + 360) % 360
                when {
                    b % 90 == 0 -> "NESW"[b / 90]
                    b % 45 == 0 -> '+'
                    b % 15 == 0 -> '.'
                    else -> ' '
                }
            },
        )
    }

    fun compass(mag: SensorState?, accel: SensorState?): List<SensorLine> {
        missing(mag, "mag", "uT")?.let { return it }
        mag!!
        val out = mutableListOf<SensorLine>()
        val deg = accel?.values?.takeIf { it.size >= 3 }?.let { heading(it, mag.values) }
        if (deg != null) {
            val rounded = deg.roundToInt() % 360
            out += header("compass", "$rounded° ${point(deg)}")
            // Rounding the tape to its step keeps the letters from jittering.
            val snapped = (deg / TAPE_STEP).roundToInt() * TAPE_STEP.toDouble()
            val strip = tape(snapped)
            val spans = strip.mapIndexedNotNull { i, c -> if (c in "NESW") SensorSpan(i, i + 1, if (c == 'N') SensorTint.RED else SensorTint.BRIGHT) else null }
            out += SensorLine(strip, SensorLine.Kind.ROW, spans)
            out += SensorLine(" ".repeat(WIDTH / 2) + "^", SensorLine.Kind.STAT, listOf(SensorSpan(WIDTH / 2, WIDTH / 2 + 1, SensorTint.GREEN)))
            out += dim("  magnetic north")
            out += BLANK
        }
        out += axes(mag, "|B|")
        // Earth's field is about 25 to 65 uT; far outside that, something magnetic is close.
        val b = magnitude(mag.values)
        if (b > 100 || b < 15) out += SensorLine("  magnet nearby?", SensorLine.Kind.PROBLEM)
        return out
    }

    // -- environment -------------------------------------------------------

    /** Height above sea level, metres, from air pressure with the standard atmosphere. Rough: weather moves it. */
    fun altitude(hPa: Double, seaLevel: Double = STANDARD_PRESSURE): Double =
        44330.0 * (1 - (hPa / seaLevel).pow(1 / 5.255))

    fun pressure(state: SensorState?): List<SensorLine> {
        missing(state, "baro", "hPa")?.let { return it }
        state!!
        val p = state.values[0]
        val spark = sparkline(state.history.map { it[0] }, SensorKind.PRESSURE.minSpan)
        val head = "  ${"%.1f".format(p).padStart(7)} hPa "
        val out = mutableListOf(header("baro", "hPa"))
        out += chip(state)
        out += SensorLine(fit(head + spark), SensorLine.Kind.STAT, sparkSpan(head.length, spark))
        out += SensorLine("  alt ~${altitude(p).roundToInt()} m", SensorLine.Kind.ROW)
        if (state.history.size >= 2) {
            val change = p - state.history.first()[0]
            out += dim("  change ${signed(change, 5)} hPa")
        }
        return out
    }

    fun lightWord(lux: Double): String = when {
        lux < 10 -> "dark"
        lux < 200 -> "dim"
        lux < 1000 -> "indoor"
        lux < 10_000 -> "bright"
        else -> "sunlight"
    }

    fun light(state: SensorState?): List<SensorLine> {
        missing(state, "light", "lux")?.let { return it }
        state!!
        val lux = state.values[0]
        val spark = lightSpark(state.history.map { it[0] })
        val head = "  ${lux.roundToInt().toString().padStart(6)} lux "
        val out = mutableListOf(header("light", "lux"))
        out += chip(state)
        out += SensorLine(fit(head + spark), SensorLine.Kind.STAT, sparkSpan(head.length, spark))
        out += SensorLine("  ${lightWord(lux)}", SensorLine.Kind.ROW)
        return out
    }

    /**
     * Most proximity sensors only say near or far: they report 0 or their
     * maximum range. Anything under the maximum counts as near.
     */
    fun near(cm: Double, maxRange: Double?): Boolean = if (maxRange != null && maxRange > 0) cm < maxRange else cm < 1

    fun proximity(state: SensorState?): List<SensorLine> {
        missing(state, "prox", "cm")?.let { return it }
        state!!
        val cm = state.values[0]
        val isNear = near(cm, state.maxRange)
        val word = if (isNear) "NEAR" else "far"
        val out = mutableListOf(header("prox", "cm"))
        out += chip(state)
        out += stat("  $word  ${fmt1(cm)} cm", if (isNear) listOf(SensorSpan(2, 6, SensorTint.ORANGE)) else emptyList())
        out += dim("  wave over the earpiece")
        return out
    }
}
