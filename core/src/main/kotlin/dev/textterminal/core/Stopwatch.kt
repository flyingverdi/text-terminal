package dev.textterminal.core

/**
 * A stopwatch kept as plain numbers, so nothing runs in the background:
 * the elapsed time is worked out from the clock whenever it is shown.
 *
 * Times are milliseconds from a monotonic clock (Android's
 * SystemClock.elapsedRealtime), so changing the phone's time doesn't affect it.
 */
data class Stopwatch(
    /** When the current run started, or null when stopped. */
    val runningSince: Long? = null,
    /** Time banked from earlier runs. */
    val bankedMs: Long = 0,
    /** Lap split times, oldest first. */
    val laps: List<Long> = emptyList(),
) {
    val isRunning: Boolean get() = runningSince != null
    val isReset: Boolean get() = !isRunning && bankedMs == 0L && laps.isEmpty()

    fun elapsed(now: Long): Long = bankedMs + (runningSince?.let { now - it } ?: 0)

    fun start(now: Long): Stopwatch = if (isRunning) this else copy(runningSince = now)

    fun stop(now: Long): Stopwatch = if (!isRunning) this else copy(runningSince = null, bankedMs = elapsed(now))

    fun lap(now: Long): Stopwatch = if (!isRunning) this else copy(laps = laps + elapsed(now))

    fun reset(): Stopwatch = Stopwatch()

    companion object {
        /** `1:23.4`, `12:05.0`, `1:02:03.9` */
        fun format(ms: Long): String {
            val tenths = ms / 100 % 10
            val totalSeconds = ms / 1000
            val h = totalSeconds / 3600
            val m = totalSeconds % 3600 / 60
            val s = totalSeconds % 60
            return if (h > 0) "%d:%02d:%02d.%d".format(h, m, s, tenths) else "%d:%02d.%d".format(m, s, tenths)
        }

        /** Whole seconds only, for the live line that updates once a second: `1:23`. */
        fun formatShort(ms: Long): String = format(ms).substringBeforeLast('.')
    }
}
