package dev.textterminal.core

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Which way the top of the phone points, in degrees from true north, from
 * its compass. [unsure] when Android says the compass needs calibrating.
 */
data class Facing(val heading: Double, val unsure: Boolean = false)

/**
 * The compass ribbon shared by Flight Radar's map and Signal Viewer's sky
 * plot: a strip of compass centred on where the phone points, lined up over
 * a round plot so the user can turn until the plot matches the world.
 */
object CompassRibbon {
    /** Degrees per character. */
    const val STEP = 5

    private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** One ribbon line; the caller picks how to draw each [Part]. */
    data class Row(val text: String, val part: Part, val spans: List<Span>)

    enum class Part { STRIP, POINTER, UNSURE }

    /**
     * `.` every 15 degrees, the eight compass points, N in red, and a `^`
     * under the middle with the heading. When north is off the strip, `<N`
     * or `N>` at the end says which way to turn. The strip is [halfWidth] * 2
     * + 1 characters, after [indent] spaces, so its middle sits over the
     * middle of a plot that is that wide.
     */
    fun rows(facing: Facing, halfWidth: Int, indent: Int): List<Row> {
        val w = halfWidth * 2 + 1
        val chars = CharArray(w) { ' ' }
        val tints = arrayOfNulls<Tint>(w)
        val h = (facing.heading % 360 + 360) % 360
        for (col in 0 until w) {
            val deg = h + (col - halfWidth) * STEP
            val off = ((deg % 15) + 15) % 15
            if (off < STEP / 2.0 || off >= 15 - STEP / 2.0) chars[col] = '.'
        }
        var northShown = false
        // North last, so it wins a crowded spot.
        (POINTS.indices.drop(1) + 0).forEach { i ->
            val label = POINTS[i]
            val offset = ((i * 45 - h + 540) % 360) - 180
            val col = halfWidth + (offset / STEP).roundToInt()
            if (col < 0 || col + label.length > w) return@forEach
            label.forEachIndexed { k, ch ->
                chars[col + k] = ch
                tints[col + k] = if (i == 0) Tint.RED else Tint.BRIGHT
            }
            if (i == 0) northShown = true
        }
        if (!northShown) {
            val left = h < 180 // north is to the left when facing east-ish
            val (at, text) = if (left) 0 to "<N" else (w - 2) to "N>"
            text.forEachIndexed { k, ch ->
                chars[at + k] = ch
                tints[at + k] = Tint.RED
            }
        }
        val pad = " ".repeat(indent)
        val strip = (pad + String(chars)).trimEnd()
        val spans = tints.indices.mapNotNull { col -> tints[col]?.let { Span(indent + col, indent + col + 1, it) } }
            .filter { it.end <= strip.length }
        val pointer = pad + " ".repeat(halfWidth) + "^ %03d %s".format(Locale.US, h.roundToInt() % 360, Geo.compass(h))
        val out = mutableListOf(
            Row(strip, Part.STRIP, spans),
            Row(pointer, Part.POINTER, listOf(Span(indent + halfWidth, indent + halfWidth + 1, Tint.MAGENTA))),
        )
        if (facing.unsure) out += Row(" compass unsure: wave in 8s", Part.UNSURE, listOf(Span(1, 27, Tint.ORANGE)))
        return out
    }
}
