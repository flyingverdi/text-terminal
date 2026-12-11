package dev.textterminal.core

/**
 * The Syma S107G toy helicopter's IR controller.
 *
 * Unlike a TV remote, the helicopter needs a steady stream: the controller
 * sends its stick positions about every 120 ms, and the helicopter powers
 * down if the stream stops. Each frame is a 2 ms header, 32 bits (most
 * significant first) and a closing mark, on a 38 kHz carrier:
 *
 *     byte 0  yaw       0 left .. 63 centre .. 127 right
 *     byte 1  pitch     0 back .. 63 level .. 127 forward
 *     byte 2  channel bit (A = 0, B = 1), then throttle 0..127
 *     byte 3  trim      63 centre
 *
 * Reverse engineered by hobbyists (see raw.org's S107G Arduino write-up);
 * Syma publishes nothing.
 */
data class SymaFrame(
    val throttle: Int = 0,
    val yaw: Int = CENTER,
    val pitch: Int = CENTER,
    val trim: Int = CENTER,
    val channel: SymaChannel = SymaChannel.A,
) {
    fun signal(): IrSignal {
        val bytes = listOf(c(yaw), c(pitch), (if (channel == SymaChannel.B) 0x80 else 0) or c(throttle), c(trim))
        val p = mutableListOf(HEADER_US, HEADER_US)
        bytes.forEach { b ->
            for (i in 7 downTo 0) {
                p += MARK_US
                p += if (b shr i and 1 == 1) ONE_US else ZERO_US
            }
        }
        p += MARK_US
        return IrSignal(38_000, p)
    }

    /** One line for the screen, e.g. `thr  64 yaw  63`. */
    fun describe() = listOf(
        "thr ${"%3d".format(c(throttle))} yaw ${"%3d".format(c(yaw))}",
        "pit ${"%3d".format(c(pitch))} trm ${"%3d".format(c(trim))}",
    )

    companion object {
        const val CENTER = 63
        const val MAX = 127
        const val HEADER_US = 2000
        const val MARK_US = 300
        const val ZERO_US = 300
        const val ONE_US = 700

        /** How often the real controller sends on channel A. */
        const val PERIOD_MS = 120L

        private fun c(v: Int) = v.coerceIn(0, MAX)
    }
}

enum class SymaChannel { A, B }
