package dev.textterminal.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Audio Scope (`scope`): a microphone spectrum analyser and sound level
 * meter. The app only feeds 16-bit samples in; everything here is plain
 * Kotlin so it can be unit tested.
 *
 * Levels are in dBFS (0 = a full-scale square wave, so a full-scale sine is
 * about -3). The meter turns them into an estimated dB SPL by adding a
 * calibration offset, since every phone's microphone differs.
 */

/** In-place radix-2 FFT. [re] and [im] must have the same power-of-two size. */
object Fft {
    fun transform(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        require(n == im.size && n > 0 && n and (n - 1) == 0) { "size must be a power of two" }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wr = cos(angle)
            val wi = sin(angle)
            for (start in 0 until n step len) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val a = start + k
                    val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
            }
            len = len shl 1
        }
    }
}

/** Frequency weightings for the level meter. */
enum class Weighting(val label: String) {
    /** Roughly how loud it sounds: the usual choice for noise. */
    A("dBA"),

    /** Flat: every frequency counts the same. */
    Z("dBZ"),
    ;

    /** Gain in dB at [hz]. */
    fun gainDb(hz: Double): Double = when (this) {
        Z -> 0.0
        A -> aWeighting(hz)
    }

    companion object {
        /** IEC 61672 A-weighting, 0 dB at 1 kHz. */
        fun aWeighting(hz: Double): Double {
            if (hz <= 0) return -200.0
            val f2 = hz * hz
            val ra = 12194.0.pow(2) * f2 * f2 /
                ((f2 + 20.6 * 20.6) * sqrt((f2 + 107.7 * 107.7) * (f2 + 737.9 * 737.9)) * (f2 + 12194.0 * 12194.0))
            return 20 * log10(ra) + 2.0
        }
    }
}

/** One analysed block of microphone samples. */
data class AudioReading(
    /** Unweighted RMS level, dBFS. */
    val dbZ: Double,
    /** A-weighted RMS level, dBFS. */
    val dbA: Double,
    /** Largest sample, dBFS. */
    val peakDb: Double,
    /** Level of each FFT bin, dBFS (a full-scale sine reads 0 in its bin). */
    val bins: DoubleArray,
    /** Width of one bin in Hz. */
    val binHz: Double,
    /** The loudest frequency, or null in near silence. */
    val dominantHz: Double?,
) {
    fun db(weighting: Weighting) = if (weighting == Weighting.A) dbA else dbZ

    override fun equals(other: Any?) = other is AudioReading && dbZ == other.dbZ && dbA == other.dbA &&
        peakDb == other.peakDb && bins.contentEquals(other.bins) && binHz == other.binHz && dominantHz == other.dominantHz

    override fun hashCode() = bins.contentHashCode() * 31 + dbZ.hashCode()
}

/** Turns [size] samples (a power of two) at [sampleRate] into an [AudioReading]. */
class AudioAnalyser(val sampleRate: Int, val size: Int = 4096) {
    private val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
    private val windowSum = window.sum()
    private val aGain = DoubleArray(size / 2) { 10.0.pow(Weighting.aWeighting(it * sampleRate.toDouble() / size) / 10) }
    private val re = DoubleArray(size)
    private val im = DoubleArray(size)

    fun analyse(samples: ShortArray): AudioReading {
        require(samples.size == size) { "expected $size samples" }
        var sum = 0.0
        var peak = 0
        val mean = samples.sumOf { it.toDouble() } / size
        for (i in 0 until size) {
            val s = samples[i] - mean
            sum += s * s
            peak = max(peak, abs(samples[i].toInt()))
            re[i] = s / FULL_SCALE * window[i]
            im[i] = 0.0
        }
        val dbZ = toDb(sqrt(sum / size) / FULL_SCALE)
        Fft.transform(re, im)

        val half = size / 2
        val bins = DoubleArray(half)
        var power = 0.0
        var weighted = 0.0
        var loudest = 1
        for (k in 0 until half) {
            val p = re[k] * re[k] + im[k] * im[k]
            if (k > 0) {
                power += p
                weighted += p * aGain[k]
                if (p > re[loudest] * re[loudest] + im[loudest] * im[loudest]) loudest = k
            }
            bins[k] = toDb(2 * sqrt(p) / windowSum)
        }
        val dbA = if (power > 0 && weighted > 0) dbZ + 10 * log10(weighted / power) else SILENCE
        val binHz = sampleRate.toDouble() / size
        val dominant = if (bins[loudest] > DOMINANT_FLOOR) interpolatedHz(bins, loudest, binHz) else null
        return AudioReading(dbZ, max(dbA, SILENCE), toDb(peak / FULL_SCALE), bins, binHz, dominant)
    }

    /** Parabolic interpolation over the loudest bin and its neighbours, for a finer frequency than one bin. */
    private fun interpolatedHz(bins: DoubleArray, k: Int, binHz: Double): Double {
        if (k <= 0 || k >= bins.size - 1) return k * binHz
        val a = bins[k - 1]
        val b = bins[k]
        val c = bins[k + 1]
        val d = a - 2 * b + c
        val shift = if (d == 0.0) 0.0 else (0.5 * (a - c) / d).coerceIn(-0.5, 0.5)
        return (k + shift) * binHz
    }

    companion object {
        const val FULL_SCALE = 32768.0
        const val SILENCE = -120.0

        /** A bin quieter than this has no clear tone. */
        const val DOMINANT_FLOOR = -75.0

        fun toDb(ratio: Double): Double = if (ratio <= 0) SILENCE else max(SILENCE, 20 * log10(ratio))
    }
}

/** Musical note names, for the loudest tone. */
object Notes {
    private val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** `A4 +0c` for 440 Hz: the nearest note and how many cents off it. */
    fun name(hz: Double): String {
        val midi = 69 + 12 * log2(hz / 440.0)
        val nearest = midi.roundToInt()
        val cents = ((midi - nearest) * 100).roundToInt()
        val octave = Math.floorDiv(nearest, 12) - 1
        val sign = if (cents < 0) "-" else "+"
        return "${names[Math.floorMod(nearest, 12)]}$octave $sign${abs(cents)}c"
    }
}

/**
 * Everything the screen shows, built up one [AudioReading] at a time by
 * [next]. Immutable so the app can hand it to Compose as it is.
 */
data class ScopeState(
    val weighting: Weighting = Weighting.A,
    /** Added to dBFS to estimate dB SPL. */
    val calibration: Int = DEFAULT_CALIBRATION,
    val held: Boolean = false,
    /** Why there is no sound, such as no microphone access. */
    val problem: String? = null,
    val reading: AudioReading? = null,
    /** Current level, dB SPL (estimated), with the meter's fast ballistics. */
    val level: Double? = null,
    /** Highest level lately, for the meter's peak marker. */
    val peakHold: Double? = null,
    val peakHoldAtMs: Long = 0,
    val min: Double? = null,
    val max: Double? = null,
    /** Energy sum and count for the average (Leq), in dBFS power. */
    val energy: Double = 0.0,
    val count: Int = 0,
    /** Displayed spectrum, one value per column in dBFS: rises at once, falls slowly. */
    val columns: List<Double> = emptyList(),
    /** Each column's recent peak and when it was set. */
    val columnPeaks: List<Double> = emptyList(),
    val columnPeakAtMs: List<Long> = emptyList(),
    /** Recent levels (dB SPL), oldest first, one per [HISTORY_STEP_MS]. */
    val history: List<Double> = emptyList(),
    val historyAtMs: Long = 0,
    private val historyMax: Double = AudioAnalyser.SILENCE,
) {
    /** The average level since the last reset (Leq), dB SPL. */
    val average: Double? get() = if (count == 0) null else 10 * log10(energy / count) + calibration

    fun next(reading: AudioReading, nowMs: Long): ScopeState {
        if (held) return this
        val db = reading.db(weighting) + calibration
        val holdExpired = nowMs - peakHoldAtMs > PEAK_HOLD_MS
        val newPeak = if (peakHold == null || db >= peakHold || holdExpired) db else peakHold
        val target = AudioFormat.spectrumColumns(reading)
        val fall = FALL_DB_PER_READING
        val cols = target.mapIndexed { i, t -> max(t, (columns.getOrNull(i) ?: t) - fall) }
        val peaks = ArrayList<Double>(cols.size)
        val peakTimes = ArrayList<Long>(cols.size)
        cols.forEachIndexed { i, c ->
            val old = columnPeaks.getOrNull(i)
            val oldAt = columnPeakAtMs.getOrNull(i) ?: 0
            if (old == null || c >= old || nowMs - oldAt > PEAK_HOLD_MS) {
                peaks += c
                peakTimes += nowMs
            } else {
                peaks += old
                peakTimes += oldAt
            }
        }
        // History keeps the loudest level of each step, so short bangs still show.
        val stepMax = max(historyMax, db)
        val (hist, histAt, histMax) = if (history.isEmpty() || nowMs - historyAtMs >= HISTORY_STEP_MS) {
            Triple((history + stepMax).takeLast(HISTORY_SIZE), nowMs, AudioAnalyser.SILENCE)
        } else {
            Triple(history, historyAtMs, stepMax)
        }
        return copy(
            problem = null,
            reading = reading,
            level = level?.let { it + (db - it) * FAST } ?: db,
            peakHold = newPeak,
            peakHoldAtMs = if (newPeak == db) nowMs else peakHoldAtMs,
            min = min(min ?: db, db),
            max = max(max ?: db, db),
            energy = energy + 10.0.pow(reading.db(weighting) / 10),
            count = count + 1,
            columns = cols,
            columnPeaks = peaks,
            columnPeakAtMs = peakTimes,
            history = hist,
            historyAtMs = histAt,
            historyMax = histMax,
        )
    }

    /** Clears the min, max, average, peaks and history. */
    fun reset(): ScopeState = ScopeState(weighting, calibration, held, problem)

    /** Switches dBA and dBZ; the statistics restart since they mixed the old weighting. */
    fun toggleWeighting(): ScopeState =
        copy(weighting = if (weighting == Weighting.A) Weighting.Z else Weighting.A).reset()

    fun calibrate(stepDb: Int): ScopeState {
        val c = (calibration + stepDb).coerceIn(MIN_CALIBRATION, MAX_CALIBRATION)
        val d = (c - calibration).toDouble()
        return copy(
            calibration = c,
            level = level?.plus(d),
            peakHold = peakHold?.plus(d),
            min = min?.plus(d),
            max = max?.plus(d),
            history = history.map { it + d },
        )
    }

    companion object {
        /** Typical for phone microphones (about -26 dBFS at 94 dB SPL); tune with the -/+ buttons. */
        const val DEFAULT_CALIBRATION = 120
        const val MIN_CALIBRATION = 60
        const val MAX_CALIBRATION = 160
        const val PEAK_HOLD_MS = 1500L
        const val HISTORY_STEP_MS = 500L
        const val HISTORY_SIZE = 18
        const val FALL_DB_PER_READING = 3.0

        /** Smoothing per reading (about 0.125 s fast ballistics at ~20 readings a second). */
        const val FAST = 0.35
    }
}

/** One line of the Audio Scope screen. */
data class ScopeLine(val text: String, val kind: Kind, val row: Int? = null) {
    enum class Kind {
        HEADER,

        /** The big level figure. */
        LEVEL,

        /** The level bar; its `#`s are coloured by loudness. */
        METER,
        STAT,

        /** A row of spectrum bars; [row] counts from 0 at the top. */
        BARS,

        /** Scales and labels. */
        AXIS,
        DIM,
        PROBLEM,
    }
}

/**
 * Lays out [ScopeState] as [WIDTH]-character lines, the same width as Signal
 * Viewer so it fits the Jelly Star at 13sp.
 */
object AudioFormat {
    const val WIDTH = 28

    /** Rows of spectrum bars. */
    const val ROWS = 10

    /** Spectrum scale, dBFS. */
    const val TOP_DB = -10.0
    const val BOTTOM_DB = -90.0

    /** Characters on the left of the spectrum for the dB scale. */
    private const val AXIS = 4
    const val COLUMNS = WIDTH - AXIS
    const val LOW_HZ = 40.0
    const val HIGH_HZ = 16000.0

    /** Meter bar range, dB SPL. */
    const val METER_LOW = 20.0
    const val METER_HIGH = 120.0
    private const val METER_CELLS = 25

    /** Lower edge of column [i]; columns are spaced evenly on a log scale. */
    fun columnLowHz(i: Int): Double = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(i.toDouble() / COLUMNS)

    /** The column showing [hz]. */
    fun columnOf(hz: Double): Int =
        (log10(hz / LOW_HZ) / log10(HIGH_HZ / LOW_HZ) * COLUMNS).toInt().coerceIn(0, COLUMNS - 1)

    /** The loudest bin in each column's band (or the nearest bin, where a band is narrower than one). */
    fun spectrumColumns(r: AudioReading): List<Double> = List(COLUMNS) { i ->
        val lo = columnLowHz(i)
        val hi = columnLowHz(i + 1)
        val first = (lo / r.binHz).roundToInt().coerceIn(1, r.bins.size - 1)
        val last = ((hi / r.binHz).roundToInt() - 1).coerceIn(first, r.bins.size - 1)
        (first..last).maxOf { r.bins[it] }
    }

    fun lines(s: ScopeState): List<ScopeLine> {
        val out = mutableListOf<ScopeLine>()
        val level = s.level
        val label = s.weighting.label
        if (s.problem != null) out += ScopeLine(s.problem.take(WIDTH), ScopeLine.Kind.PROBLEM)

        out += ScopeLine("LEVEL", ScopeLine.Kind.HEADER)
        val big = level?.let { "${it.roundToInt()} $label" } ?: "-- $label"
        val peak = s.peakHold?.let { "peak ${it.roundToInt()}" } ?: ""
        out += ScopeLine(spread(" $big", peak), ScopeLine.Kind.LEVEL)
        out += ScopeLine(meter(level, s.peakHold), ScopeLine.Kind.METER)
        out += ScopeLine(meterScale(), ScopeLine.Kind.AXIS)
        out += ScopeLine(
            " min ${num(s.min)}  avg ${num(s.average)}  max ${num(s.max)}".take(WIDTH),
            ScopeLine.Kind.STAT,
        )
        out += ScopeLine(" ${history(s.history)}", ScopeLine.Kind.DIM)
        out += ScopeLine(" ${describe(level)}".take(WIDTH), ScopeLine.Kind.DIM)

        out += ScopeLine("SPECTRUM", ScopeLine.Kind.HEADER)
        val tone = s.reading?.dominantHz
        out += ScopeLine(
            if (tone == null) " tone --" else " tone ${hz(tone)}  ${Notes.name(tone)}".take(WIDTH),
            ScopeLine.Kind.STAT,
        )
        val cols = s.columns.ifEmpty { List(COLUMNS) { AudioAnalyser.SILENCE } }
        val peaks = s.columnPeaks.ifEmpty { cols }
        for (row in 0 until ROWS) {
            val rowTop = TOP_DB - row * step()
            val rowBottom = rowTop - step()
            val axis = when (row) {
                0 -> TOP_DB.roundToInt().toString()
                ROWS / 2 -> (TOP_DB - ROWS / 2 * step()).roundToInt().toString()
                ROWS - 1 -> rowBottom.roundToInt().toString()
                else -> ""
            }.padStart(AXIS - 1) + "|"
            val bars = buildString {
                for (c in 0 until COLUMNS) {
                    append(
                        when {
                            cols[c] > rowBottom + step() / 2 -> '#'
                            peaks[c] > rowBottom && peaks[c] <= rowTop -> '-'
                            row == ROWS - 1 && cols[c] > rowBottom -> '#'
                            else -> ' '
                        },
                    )
                }
            }
            out += ScopeLine(axis + bars, ScopeLine.Kind.BARS, row)
        }
        out += ScopeLine(" ".repeat(AXIS - 1) + "+" + "-".repeat(COLUMNS), ScopeLine.Kind.AXIS)
        out += ScopeLine(frequencyScale(), ScopeLine.Kind.AXIS)
        out += ScopeLine(" cal ${if (s.calibration >= 0) "+" else ""}${s.calibration} dB (est. SPL)", ScopeLine.Kind.DIM)
        if (s.held) out += ScopeLine(" held: tap hold to resume", ScopeLine.Kind.DIM)
        return out
    }

    private fun step() = (TOP_DB - BOTTOM_DB) / ROWS

    private fun num(v: Double?) = v?.roundToInt()?.toString()?.padStart(3) ?: " --"

    /** `440 Hz` or `2.5 kHz`. */
    fun hz(v: Double): String = when {
        v < 1000 -> "${v.roundToInt()} Hz"
        v < 10000 -> "${(v / 100).roundToInt() / 10.0} kHz"
        else -> "${(v / 1000).roundToInt()} kHz"
    }

    /** `[######|----------  ]`: level as `#`, peak as `|`. */
    fun meter(level: Double?, peak: Double?): String {
        fun cell(v: Double) = ((v - METER_LOW) / (METER_HIGH - METER_LOW) * METER_CELLS).roundToInt().coerceIn(0, METER_CELLS)
        val filled = level?.let(::cell) ?: 0
        val peakAt = peak?.let { cell(it) - 1 }?.takeIf { it >= filled }
        val inner = CharArray(METER_CELLS) { i ->
            when {
                i < filled -> '#'
                i == peakAt -> '|'
                else -> '.'
            }
        }
        return "[${String(inner)}]"
    }

    /** dB labels under the meter: one every 20 dB. */
    fun meterScale(): String {
        val chars = CharArray(WIDTH) { ' ' }
        var db = METER_LOW.toInt()
        while (db <= METER_HIGH) {
            val text = db.toString()
            val at = 1 + ((db - METER_LOW) / (METER_HIGH - METER_LOW) * METER_CELLS).roundToInt() - text.length / 2
            val start = at.coerceIn(0, WIDTH - text.length)
            text.forEachIndexed { i, ch -> chars[start + i] = ch }
            db += 20
        }
        return String(chars).trimEnd()
    }

    /** Frequency labels under the spectrum, under their column; decades first, others where they fit. */
    fun frequencyScale(): String {
        val chars = CharArray(WIDTH) { ' ' }
        val labels = listOf(
            100.0 to "100", 1000.0 to "1k", 10000.0 to "10k",
            50.0 to "50", 200.0 to "200", 500.0 to "500", 2000.0 to "2k", 5000.0 to "5k",
        )
        for ((hz, text) in labels) {
            val start = (AXIS + columnOf(hz)).coerceAtMost(WIDTH - text.length)
            val from = (start - 1).coerceAtLeast(0)
            val to = (start + text.length).coerceAtMost(WIDTH - 1)
            if ((from..to).any { chars[it] != ' ' }) continue
            text.forEachIndexed { i, ch -> chars[start + i] = ch }
        }
        return String(chars).trimEnd()
    }

    private const val RAMP = " .:-=+*#%@"

    /** The last few seconds of level as a one-line ASCII ramp, 30 to 110 dB. */
    fun history(levels: List<Double>): String {
        val body = levels.joinToString("") { v ->
            val i = ((v - 30) / 80 * (RAMP.length - 1)).roundToInt().coerceIn(0, RAMP.length - 1)
            RAMP[i].toString()
        }
        return ("last ${ScopeState.HISTORY_SIZE * ScopeState.HISTORY_STEP_MS / 1000}s " + body.padStart(ScopeState.HISTORY_SIZE)).take(WIDTH - 1)
    }

    /** What a level is like, in plain words. */
    fun describe(db: Double?): String = when {
        db == null -> "waiting for the mic"
        db < 30 -> "very quiet: empty room"
        db < 45 -> "quiet: library"
        db < 60 -> "moderate: office, chat"
        db < 75 -> "busy: traffic, vacuum"
        db < 85 -> "loud: noisy restaurant"
        db < 100 -> "very loud: limit exposure"
        else -> "harmful: protect ears"
    }

    /** [left] and [right] on one [WIDTH] line, [right] flush right. */
    private fun spread(left: String, right: String): String {
        if (right.isEmpty()) return left.take(WIDTH)
        val gap = WIDTH - left.length - right.length
        return if (gap < 1) (left + " " + right).take(WIDTH) else left + " ".repeat(gap) + right
    }
}
