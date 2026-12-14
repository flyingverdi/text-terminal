package dev.textterminal.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The text charts on the signal screen: strength sparklines, the satellite
 * sky plot and the Wi-Fi channel map. Plain ASCII only, because the phone's
 * monospace font has no block characters and a fallback font would break
 * the columns.
 */
object SignalCharts {
    // -- sparklines --------------------------------------------------------

    /** Lowest to highest. A blank is a gap with no reading. */
    const val SPARK = "_.:-=+*#"

    /** How far back a sparkline reaches. */
    const val HISTORY_MS = 10 * 60_000L

    /**
     * [values] (time, dBm) from the last [HISTORY_MS] before [now] as [width]
     * characters, oldest on the left. Each character averages its slice of
     * time; [low] maps to `_` and [high] to `#`.
     */
    fun sparkline(values: List<Pair<Long, Int>>, now: Long, width: Int, low: Int, high: Int): String {
        val start = now - HISTORY_MS
        val slice = HISTORY_MS.toDouble() / width
        val sums = DoubleArray(width)
        val counts = IntArray(width)
        values.forEach { (at, v) ->
            if (at in start..now) {
                val i = ((at - start) / slice).toInt().coerceIn(0, width - 1)
                sums[i] += v.toDouble()
                counts[i]++
            }
        }
        return String(
            CharArray(width) { i ->
                if (counts[i] == 0) {
                    ' '
                } else {
                    val f = (sums[i] / counts[i] - low) / (high - low)
                    SPARK[(f * SPARK.length).toInt().coerceIn(0, SPARK.length - 1)]
                }
            },
        )
    }

    /** Colours each sparkline character from red to green by its height, starting at column [offset]. */
    fun sparkSpans(spark: String, offset: Int): List<Span> = spark.mapIndexedNotNull { i, c ->
        val step = SPARK.indexOf(c)
        if (step < 0) null else Span(offset + i, offset + i + 1, levelTint(step * 5 / SPARK.length))
    }

    /** Red to green for a 0 to 4 signal level. */
    fun levelTint(level: Int): Tint = when (level.coerceIn(0, 4)) {
        4, 3 -> Tint.GREEN
        2 -> Tint.YELLOW
        1 -> Tint.ORANGE
        else -> Tint.RED
    }

    // -- sky plot ----------------------------------------------------------

    /** Half the plot's height in lines, and half its width in characters (characters are about twice as tall as wide). */
    const val SKY_RY = 5
    const val SKY_RX = 11

    /**
     * Satellites as seen looking up: north at the top, east on the right
     * (as on a map), the horizon on the ring and straight up in the middle.
     * Each satellite is its constellation's letter, upper case if it is used
     * in the fix. When two land on one spot the used, then stronger, one wins.
     * [facing] (the phone's compass heading) puts a `*` on the horizon where
     * the phone points, under any satellite there.
     */
    fun skyPlot(sats: List<Satellite>, indent: Int = 2, facing: Double? = null): List<SignalLine> {
        val h = SKY_RY * 2 + 1
        val w = SKY_RX * 2 + 1
        val grid = Array(h) { CharArray(w) { ' ' } }
        val tints = Array(h) { arrayOfNulls<Tint>(w) }

        // The horizon ring and the zenith.
        for (deg in 0 until 360 step 3) {
            val (x, y) = place(0.0, deg.toDouble())
            grid[y][x] = '.'
        }
        grid[SKY_RY][SKY_RX] = '+'
        // Only north is labelled: E and S are also satellite letters.
        grid[0][SKY_RX] = 'N'
        facing?.let {
            val (x, y) = place(0.0, it)
            grid[y][x] = '*'
            tints[y][x] = Tint.MAGENTA
        }

        sats.filter { it.elevation >= 0 }
            .sortedWith(compareBy<Satellite> { it.usedInFix }.thenBy { it.cn0 }) // best last, so it wins
            .forEach { sat ->
                val (x, y) = place(sat.elevation, sat.azimuth)
                grid[y][x] = if (sat.usedInFix) sat.constellation.letter else sat.constellation.letter.lowercaseChar()
                tints[y][x] = sat.constellation.tint
            }

        val pad = " ".repeat(indent)
        return grid.mapIndexed { row, chars ->
            val text = (pad + String(chars)).trimEnd()
            val spans = chars.indices.mapNotNull { col ->
                val tint = tints[row][col] ?: if (row == 0 && chars[col] == 'N') Tint.BRIGHT else null
                tint?.let { Span(indent + col, indent + col + 1, it) }
            }.filter { it.end <= text.length }
            SignalLine(text, SignalLine.Kind.DIM, spans = spans)
        }
    }

    /** The [CompassRibbon] lined up over the sky plot, so the phone can be turned to match it. */
    fun skyRibbon(facing: Facing, indent: Int = 2): List<SignalLine> = CompassRibbon.rows(facing, SKY_RX, indent).map {
        val kind = if (it.part == CompassRibbon.Part.POINTER) SignalLine.Kind.STAT else SignalLine.Kind.DIM
        SignalLine(it.text, kind, spans = it.spans)
    }

    /** Grid column and row for an elevation and azimuth. */
    private fun place(elevation: Double, azimuth: Double): Pair<Int, Int> {
        val r = (90 - elevation.coerceIn(0.0, 90.0)) / 90
        val a = Math.toRadians(azimuth)
        val x = (SKY_RX + r * SKY_RX * sin(a)).roundToInt().coerceIn(0, SKY_RX * 2)
        val y = (SKY_RY - r * SKY_RY * cos(a)).roundToInt().coerceIn(0, SKY_RY * 2)
        return x to y
    }

    /** `G gps  E gal` for the constellations in [sats], wrapped to [width]. */
    fun skyLegend(sats: List<Satellite>, width: Int, indent: Int = 2, withFacing: Boolean = false): List<SignalLine> {
        val present = Constellation.entries.filter { c -> sats.any { it.constellation == c && it.elevation >= 0 } }
        val out = mutableListOf<SignalLine>()
        var text = " ".repeat(indent)
        var spans = mutableListOf<Span>()
        present.forEach { c ->
            val item = "${c.letter} ${c.short.lowercase()}"
            val sep = if (text.isBlank()) "" else "  "
            if (text.length + sep.length + item.length > width) {
                out += SignalLine(text, SignalLine.Kind.DIM, spans = spans)
                text = " ".repeat(indent)
                spans = mutableListOf()
            }
            val start = text.length + (if (text.isBlank()) 0 else 2)
            text += (if (text.isBlank()) "" else "  ") + item
            spans += Span(start, start + 1, c.tint)
        }
        if (text.isNotBlank()) out += SignalLine(text, SignalLine.Kind.DIM, spans = spans)
        if (out.isNotEmpty()) out += SignalLine(" ".repeat(indent) + "N up, E right; CAPS: used", SignalLine.Kind.DIM)
        if (out.isNotEmpty() && withFacing) {
            out += SignalLine(" ".repeat(indent) + "* where the phone points", SignalLine.Kind.DIM, spans = listOf(Span(indent, indent + 1, Tint.MAGENTA)))
        }
        return out
    }

    // -- wifi channels -----------------------------------------------------

    /** The 2.4 GHz channels that don't overlap each other: the only sensible choices. */
    val CLEAR_24 = listOf(1, 6, 11)

    /** 5 GHz channels without radar checks (UNII-1 and UNII-3), which every router can use. */
    val NON_DFS_5 = listOf(36, 40, 44, 48, 149, 153, 157, 161, 165)

    private fun channelMhz(channel: Int, band: String): Int = when (band) {
        "2G" -> if (channel == 14) 2484 else 2407 + channel * 5
        else -> 5000 + channel * 5
    }

    /**
     * How much of [net]'s signal spills onto the 20 MHz channel centred at
     * [mhz]: 1 on its own channel, falling to 0 where they stop overlapping.
     * A wide 5 GHz channel covers each 20 MHz part of it fully.
     */
    private fun overlap(net: WifiNetwork, mhz: Int): Double {
        val width = net.widthMhz ?: 20
        val centre = net.centerMhz?.takeIf { width > 20 && it > 0 } ?: net.frequencyMhz
        // 2.4 GHz signals are really 22 MHz wide.
        val own = if (net.frequencyMhz < 3000) maxOf(width, 22) else width
        val reach = (own + 20) / 2.0
        val d = abs(centre - mhz).toDouble()
        if (d >= reach) return 0.0
        return if (own > 22) 1.0 else 1 - d / reach
    }

    private fun overlaps(net: WifiNetwork, mhz: Int) = overlap(net, mhz) > 0

    /**
     * How crowded the 20 MHz [channel] is: each network that overlaps it
     * counts 1 to 5 by how loud it is here (so a weak far-off network
     * matters less than the neighbour's router), times how much it overlaps.
     */
    fun congestion(nets: List<WifiNetwork>, channel: Int, band: String): Double {
        val mhz = channelMhz(channel, band)
        return nets.filter { SignalFormat.wifiBand(it.frequencyMhz) == band }
            .sumOf { (SignalFormat.rssiLevel(it.rssi) + 1) * overlap(it, mhz) }
    }

    /** How many networks overlap [channel], however loud. */
    fun overlapping(nets: List<WifiNetwork>, channel: Int, band: String): Int {
        val mhz = channelMhz(channel, band)
        return nets.count { SignalFormat.wifiBand(it.frequencyMhz) == band && overlaps(it, mhz) }
    }

    /** The quietest of [choices], the lower channel winning a tie. */
    fun quietest(nets: List<WifiNetwork>, choices: List<Int>, band: String): Int =
        choices.minWith(compareBy<Int> { congestion(nets, it, band) }.thenBy { it })

    /** Rows of the 2.4 GHz bar chart. */
    const val MAP_ROWS = 4

    /**
     * A bar per 2.4 GHz channel 1 to 13, taller where it is more crowded,
     * then a channel ruler. The quietest of 1, 6 and 11 is green, the busiest
     * bars red.
     */
    fun channelMap(nets: List<WifiNetwork>, indent: Int = 2): List<SignalLine> {
        val channels = 1..13
        val scores = channels.map { congestion(nets, it, "2G") }
        val top = scores.max().coerceAtLeast(0.001)
        val best = quietest(nets, CLEAR_24, "2G")
        val pad = " ".repeat(indent)
        fun tint(ch: Int, score: Double): Tint = when {
            ch == best -> Tint.GREEN
            score * 3 >= top * 2 -> Tint.RED
            score * 3 >= top -> Tint.YELLOW
            else -> Tint.CYAN
        }
        val rows = (MAP_ROWS downTo 1).map { row ->
            val spans = mutableListOf<Span>()
            val text = buildString {
                append(pad)
                channels.forEachIndexed { i, ch ->
                    val height = kotlin.math.ceil(scores[i] / top * MAP_ROWS - 1e-9).toInt() // round up: any network shows
                    if (height >= row) {
                        spans += Span(length, length + 1, tint(ch, scores[i]))
                        append('#')
                    } else {
                        // A faint baseline so empty channels still read as channels.
                        append(if (row == 1) '.' else ' ')
                    }
                    append(' ')
                }
            }.trimEnd()
            SignalLine(text, SignalLine.Kind.DIM, spans = spans.filter { it.end <= text.length })
        }
        // `1         6         11  `: bar n sits at column 2(n-1).
        val ruler = CharArray(26) { ' ' }
        listOf(1, 6, 11).forEach { ch -> "$ch".forEachIndexed { k, c -> ruler[(ch - 1) * 2 + k] = c } }
        val rulerText = (pad + String(ruler)).trimEnd()
        val rulerSpan = Span(indent + (best - 1) * 2, indent + (best - 1) * 2 + "$best".length, Tint.GREEN)
        return rows + SignalLine(rulerText, SignalLine.Kind.DIM, spans = listOf(rulerSpan))
    }

    /** `  36-48:   2 0 1 0` with the quiet channels green. */
    fun channelCounts(nets: List<WifiNetwork>, label: String, channels: List<Int>, band: String, indent: Int = 2): SignalLine {
        val spans = mutableListOf<Span>()
        val text = buildString {
            append(" ".repeat(indent)).append(label)
            channels.forEach { ch ->
                append(' ')
                val n = overlapping(nets, ch, band)
                val digit = if (n > 9) "+" else "$n"
                spans += Span(length, length + 1, if (n == 0) Tint.GREEN else if (n >= 3) Tint.RED else Tint.YELLOW)
                append(digit)
            }
        }
        return SignalLine(text, SignalLine.Kind.DIM, spans = spans)
    }

    // -- cell bands --------------------------------------------------------

    /** Rough downlink frequency of common LTE (`b`) and NR (`n`) bands, for a feel of range and speed. */
    fun bandMhz(tech: String, band: Int): String? {
        val lte = mapOf(
            1 to "2100", 2 to "1900", 3 to "1800", 4 to "2100", 5 to "850", 7 to "2600", 8 to "900", 12 to "700",
            13 to "700", 14 to "700", 17 to "700", 20 to "800", 25 to "1900", 26 to "850", 28 to "700", 29 to "700",
            30 to "2300", 38 to "2600", 40 to "2300", 41 to "2500", 42 to "3500", 46 to "5200", 48 to "3600",
            66 to "2100", 71 to "600",
        )
        val nr = mapOf(
            1 to "2100", 2 to "1900", 3 to "1800", 5 to "850", 7 to "2600", 8 to "900", 12 to "700", 14 to "700",
            20 to "800", 25 to "1900", 28 to "700", 30 to "2300", 38 to "2600", 41 to "2500", 48 to "3600",
            66 to "2100", 70 to "2000", 71 to "600", 77 to "3700", 78 to "3500", 79 to "4700",
            257 to "28G", 258 to "26G", 260 to "39G", 261 to "28G",
        )
        return if (tech == "NR") nr[band] else if (tech == "LTE") lte[band] else null
    }
}
