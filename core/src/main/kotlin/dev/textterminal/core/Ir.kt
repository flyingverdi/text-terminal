package dev.textterminal.core

/**
 * The `ir` remote: named remotes with named buttons, each button an IR code
 * that the phone's IR blaster sends.
 *
 * Everything here is plain data so it can be tested without a phone. The app
 * hands an [IrSignal] to Android's ConsumerIrManager, which takes a carrier
 * frequency and a list of on/off times in microseconds, starting with "on".
 *
 * Codes are written the way Flipper Zero's .ir files and IRDB write them:
 * a protocol name, then the address and command in hex.
 *
 *     nec 04 08          LG TV power
 *     samsung32 07 02    Samsung TV power
 *     sirc 01 15         Sony TV power
 *     rc5 00 0c          Philips TV power
 *     pronto 0000 006d … any code, from a Pronto hex dump
 *     raw 38000 9000 4500 560 …   any code, as on/off microseconds
 *
 * Android can only send IR, not receive it, so codes cannot be learned by
 * pointing the old remote at the phone; they have to be typed or pasted.
 */
data class IrSignal(val frequencyHz: Int, val pattern: List<Int>) {
    val durationUs: Long get() = pattern.sumOf { it.toLong() }
}

sealed interface IrCode {
    /** [toggle] flips on each press for protocols that use it (RC5), so a TV can tell two presses from one held. */
    fun signal(toggle: Boolean = false): IrSignal

    /** The code as typed, e.g. `nec 04 08`; [IrCodes.parse] reads it back. */
    fun format(): String

    /** NEC, used by LG and many others. An address over FF is the 16-bit "extended" form (Flipper's NECext). */
    data class Nec(val address: Int, val command: Int) : IrCode {
        override fun signal(toggle: Boolean): IrSignal {
            val addr = if (address > 0xFF) address else address or (address.inv() and 0xFF shl 8)
            val cmd = if (command > 0xFF) command else command or (command.inv() and 0xFF shl 8)
            return pulseDistance(38_000, 9000, 4500, 562, 562, 1687, addr.toLong() or (cmd.toLong() shl 16), 32)
        }

        override fun format() = "nec ${hex(address)} ${hex(command)}"
    }

    /** Samsung's 32-bit code: the address twice, then the command and its inverse. */
    data class Samsung32(val address: Int, val command: Int) : IrCode {
        override fun signal(toggle: Boolean): IrSignal {
            val bits = address.toLong() or (address.toLong() shl 8) or (command.toLong() shl 16) or ((command.inv() and 0xFF).toLong() shl 24)
            return pulseDistance(38_000, 4500, 4500, 560, 560, 1690, bits, 32)
        }

        override fun format() = "samsung32 ${hex(address)} ${hex(command)}"
    }

    /**
     * Sony SIRC in its 12, 15 and 20-bit forms. Sony TVs only act on a code
     * they see at least three times, so the frame is sent three times, 45 ms apart.
     */
    data class Sirc(val bits: Int, val address: Int, val command: Int) : IrCode {
        override fun signal(toggle: Boolean): IrSignal {
            val value = command.toLong() or (address.toLong() shl 7)
            val frame = mutableListOf(2400, 600)
            for (i in 0 until bits) {
                frame += if (value shr i and 1L == 1L) 1200 else 600
                frame += 600
            }
            val gap = SIRC_PERIOD_US - frame.sum() + 600
            val pattern = mutableListOf<Int>()
            repeat(3) { n ->
                pattern += frame.dropLast(1)
                if (n < 2) pattern += gap
            }
            return IrSignal(40_000, pattern)
        }

        override fun format() = "${if (bits == 12) "sirc" else "sirc$bits"} ${hex(address)} ${hex(command)}"
    }

    /** Philips RC5 (and RC5X, for commands 40 to 7F). */
    data class Rc5(val address: Int, val command: Int) : IrCode {
        override fun signal(toggle: Boolean): IrSignal {
            // Start bit, field bit (inverted 7th command bit), toggle, 5 address bits, 6 command bits; MSB first.
            val bits = mutableListOf(true, command < 0x40, toggle)
            for (i in 4 downTo 0) bits += address shr i and 1 == 1
            for (i in 5 downTo 0) bits += command shr i and 1 == 1
            // Manchester: a 1 is off then on, a 0 is on then off, each half 889 us.
            val levels = bits.flatMap { if (it) listOf(false, true) else listOf(true, false) }
            return IrSignal(36_000, runs(levels, RC5_HALF_US))
        }

        override fun format() = "rc5 ${hex(address)} ${hex(command)}"
    }

    /** Pronto hex, the format most remote code databases offer. Only learned (0000) codes. */
    data class Pronto(val words: List<Int>) : IrCode {
        override fun signal(toggle: Boolean): IrSignal {
            val unitUs = words[1] * PRONTO_CLOCK_US
            val once = words[2]
            val repeat = words[3]
            // Send the one-time part, or the repeat part if there is no one-time part.
            val pairs = if (once > 0) once else repeat
            val times = words.subList(4, 4 + 2 * pairs).map { Math.round(it * unitUs).toInt().coerceAtLeast(1) }
            return IrSignal(Math.round(1_000_000 / unitUs).toInt(), times.dropLast(1))
        }

        override fun format() = "pronto " + words.joinToString(" ") { "%04x".format(it) }
    }

    /** On/off times in microseconds, starting with on. */
    data class Raw(val frequencyHz: Int, val pattern: List<Int>) : IrCode {
        override fun signal(toggle: Boolean) = IrSignal(frequencyHz, pattern)
        override fun format() = "raw $frequencyHz " + pattern.joinToString(" ")
    }

    companion object {
        const val SIRC_PERIOD_US = 45_000
        const val RC5_HALF_US = 889

        /** One Pronto time unit is this many periods of its 4.145 MHz reference clock. */
        const val PRONTO_CLOCK_US = 0.241246

        private fun hex(n: Int) = "%02x".format(n)

        /** NEC-style: a leader, then each bit (LSB first) as a short mark and a short or long space, then a stop mark. */
        private fun pulseDistance(freq: Int, leadOn: Int, leadOff: Int, mark: Int, zero: Int, one: Int, value: Long, bits: Int): IrSignal {
            val p = mutableListOf(leadOn, leadOff)
            for (i in 0 until bits) {
                p += mark
                p += if (value shr i and 1L == 1L) one else zero
            }
            p += mark
            return IrSignal(freq, p)
        }

        /** Joins equal neighbouring levels into one time; drops a leading "off", since a pattern starts on. */
        private fun runs(levels: List<Boolean>, unit: Int): List<Int> {
            val out = mutableListOf<Int>()
            var last: Boolean? = null
            for (on in levels.dropWhile { !it }) {
                if (on == last) out[out.lastIndex] += unit else out += unit
                last = on
            }
            if (last == false) out.removeAt(out.lastIndex)
            return out
        }
    }
}

object IrCodes {
    /** Android refuses patterns longer than this (ConsumerIrService). */
    const val MAX_DURATION_US = 2_000_000L

    /** Protocol names, with the spellings Flipper and IRDB use. */
    val PROTOCOLS = listOf("nec", "necext", "samsung32", "sirc", "sirc15", "sirc20", "rc5", "rc5x", "pronto", "raw")

    /**
     * Reads a typed code such as `nec 04 08`. Throws [IllegalArgumentException]
     * with a short message that fits the screen when it can't.
     */
    fun parse(text: String): IrCode {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(words.isNotEmpty()) { "ir: missing code" }
        val proto = words[0].lowercase()
        val args = words.drop(1)
        fun two(maxAddr: Int, maxCmd: Int): Pair<Int, Int> {
            require(args.size == 2) { "ir: $proto <addr> <cmd>" }
            val a = hex(args[0]) ?: throw IllegalArgumentException("ir: bad hex '${args[0]}'")
            val c = hex(args[1]) ?: throw IllegalArgumentException("ir: bad hex '${args[1]}'")
            require(a <= maxAddr) { "ir: address over ${"%x".format(maxAddr)}" }
            require(c <= maxCmd) { "ir: command over ${"%x".format(maxCmd)}" }
            return a to c
        }
        return when (proto) {
            "nec", "necext", "nec42" -> two(0xFFFF, 0xFFFF).let { (a, c) -> IrCode.Nec(a, c) }
            "samsung", "samsung32" -> two(0xFF, 0xFF).let { (a, c) -> IrCode.Samsung32(a, c) }
            "sirc", "sony", "sirc12", "sony12" -> two(0x1F, 0x7F).let { (a, c) -> IrCode.Sirc(12, a, c) }
            "sirc15", "sony15" -> two(0xFF, 0x7F).let { (a, c) -> IrCode.Sirc(15, a, c) }
            "sirc20", "sony20" -> two(0x1FFF, 0x7F).let { (a, c) -> IrCode.Sirc(20, a, c) }
            "rc5", "rc5x" -> two(0x1F, 0x7F).let { (a, c) -> IrCode.Rc5(a, c) }
            "pronto" -> parsePronto(args)
            "raw" -> parseRaw(args)
            else -> throw IllegalArgumentException("ir: unknown type '$proto'")
        }.also { check(it) }
    }

    private fun parsePronto(args: List<String>): IrCode {
        val words = args.map { w -> w.takeIf { it.length == 4 }?.let(::hex) ?: throw IllegalArgumentException("ir: bad pronto '$w'") }
        require(words.size >= 6) { "ir: pronto too short" }
        require(words[0] == 0) { "ir: only pronto 0000" }
        require(words[1] > 0) { "ir: bad pronto freq" }
        require(words[2] + words[3] > 0 && words.size == 4 + 2 * (words[2] + words[3])) { "ir: pronto length off" }
        return IrCode.Pronto(words)
    }

    private fun parseRaw(args: List<String>): IrCode {
        require(args.size >= 2) { "ir: raw <hz> <us>..." }
        val f = args[0].lowercase()
        val freq = if (f.endsWith("k")) f.dropLast(1).toDoubleOrNull()?.times(1000)?.toInt() else f.toIntOrNull()
        require(freq != null && freq in 10_000..500_000) { "ir: bad freq '${args[0]}'" }
        val times = args.drop(1).map { it.removePrefix("+").removePrefix("-").toIntOrNull()?.takeIf { n -> n > 0 } ?: throw IllegalArgumentException("ir: bad time '$it'") }
        return IrCode.Raw(freq, if (times.size % 2 == 0) times.dropLast(1) else times)
    }

    /** Throws if Android would refuse to send [code]. */
    fun check(code: IrCode) {
        val s = code.signal()
        require(s.pattern.isNotEmpty() && s.pattern.all { it > 0 }) { "ir: empty code" }
        require(s.durationUs <= MAX_DURATION_US) { "ir: code over 2s" }
    }

    private fun hex(s: String): Int? = s.lowercase().removePrefix("0x").takeIf { it.length in 1..4 }?.toIntOrNull(16)
}

data class IrButton(val name: String, val code: IrCode)

data class IrRemote(val name: String, val buttons: List<IrButton>, val builtIn: Boolean = false) {
    fun button(name: String) = buttons.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

/** What the phone's IR blaster can do: the carrier frequencies it supports, in Hz. */
data class IrInfo(val frequencies: List<IntRange>) {
    fun supports(hz: Int) = frequencies.isEmpty() || frequencies.any { hz in it }
}

/**
 * The saved remotes, plus a few built-in TV remotes that the user's own
 * remotes of the same name replace. Saved as one text line per button:
 * `<remote> <button> <code>`.
 */
data class IrRemotes(val saved: List<IrRemote> = emptyList()) {
    /** Built-ins first, then the user's, each in the order made; a saved remote replaces a built-in of the same name. */
    val all: List<IrRemote>
        get() = PRESETS.filter { p -> saved.none { it.name == p.name } } + saved

    fun find(name: String) = all.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Adds or replaces one button. Changing a built-in remote saves a copy of it first. */
    fun put(remote: String, button: String, code: IrCode): IrRemotes {
        val base = if (saved.none { it.name == remote }) {
            PRESETS.firstOrNull { it.name == remote }?.let { IrRemotes(saved + it.copy(builtIn = false)) } ?: this
        } else {
            this
        }
        return base.withButton(remote, button, code)
    }

    private fun withButton(remote: String, button: String, code: IrCode): IrRemotes {
        val r = saved.firstOrNull { it.name == remote } ?: return IrRemotes(saved + IrRemote(remote, listOf(IrButton(button, code))))
        val buttons = if (r.button(button) != null) {
            r.buttons.map { if (it.name == button) IrButton(button, code) else it }
        } else {
            r.buttons + IrButton(button, code)
        }
        return IrRemotes(saved.map { if (it.name == remote) r.copy(buttons = buttons) else it })
    }

    /** Removes a whole saved remote, or one button of it. Removing a built-in's copy brings the built-in back. */
    fun remove(remote: String, button: String?): IrRemotes {
        if (button == null) return IrRemotes(saved.filter { it.name != remote })
        return IrRemotes(
            saved.mapNotNull { r ->
                if (r.name != remote) r else r.copy(buttons = r.buttons.filter { it.name != button }).takeIf { it.buttons.isNotEmpty() }
            },
        )
    }

    fun serialize(): String = saved.flatMap { r -> r.buttons.map { "${r.name} ${it.name} ${it.code.format()}" } }.joinToString("\n")

    companion object {
        /** Remote and button names: short, one word, so they fit as buttons on the remote screen. */
        val NAME = Regex("[a-z0-9+\\-_.]{1,10}")

        /** Words `ir` uses itself, so no remote can be called them. */
        val RESERVED = setOf("add", "rm", "help", "list", "show", "status", "heli", "syma")

        /** Reads [serialize]'s text, skipping any line it can't read so one bad code can't lose the rest. */
        fun parse(text: String): IrRemotes {
            var out = IrRemotes()
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                val parts = line.split(Regex("\\s+"), limit = 3)
                if (parts.size < 3) return@forEach
                val code = try { IrCodes.parse(parts[2]) } catch (e: IllegalArgumentException) { return@forEach }
                out = out.withButton(parts[0], parts[1], code)
            }
            return out
        }

        private fun preset(name: String, vararg buttons: Pair<String, IrCode>) =
            IrRemote(name, buttons.map { (n, c) -> IrButton(n, c) }, builtIn = true)

        /**
         * Built-in remotes: common TV codes from Flipper Zero's universal TV
         * remote, which most TVs of those brands answer to, then the remotes
         * kept as Flipper .ir files in this package's `ir/` resources.
         */
        val PRESETS: List<IrRemote> by lazy { TV_PRESETS + FILES.map(::loadBuiltIn) }

        /** The `.ir` files under resources/dev/textterminal/core/ir/, by remote name. */
        val FILES = listOf("vizio", "pioneer")

        private fun loadBuiltIn(name: String): IrRemote {
            val text = IrRemotes::class.java.getResourceAsStream("ir/$name.ir")?.use { it.readBytes().decodeToString() }
                ?: error("missing ir/$name.ir")
            return IrRemote(name, FlipperIr.parse(text).buttons, builtIn = true)
        }

        private val TV_PRESETS = listOf(
            preset(
                "samsung",
                "power" to IrCode.Samsung32(0x07, 0x02),
                "vol+" to IrCode.Samsung32(0x07, 0x07),
                "vol-" to IrCode.Samsung32(0x07, 0x0B),
                "mute" to IrCode.Samsung32(0x07, 0x0F),
                "ch+" to IrCode.Samsung32(0x07, 0x12),
                "ch-" to IrCode.Samsung32(0x07, 0x10),
            ),
            preset(
                "lg",
                "power" to IrCode.Nec(0x04, 0x08),
                "vol+" to IrCode.Nec(0x04, 0x02),
                "vol-" to IrCode.Nec(0x04, 0x03),
                "mute" to IrCode.Nec(0x04, 0x09),
                "ch+" to IrCode.Nec(0x04, 0x00),
                "ch-" to IrCode.Nec(0x04, 0x01),
            ),
            preset(
                "sony",
                "power" to IrCode.Sirc(12, 0x01, 0x15),
                "vol+" to IrCode.Sirc(12, 0x01, 0x12),
                "vol-" to IrCode.Sirc(12, 0x01, 0x13),
                "mute" to IrCode.Sirc(12, 0x01, 0x14),
                "ch+" to IrCode.Sirc(12, 0x01, 0x10),
                "ch-" to IrCode.Sirc(12, 0x01, 0x11),
            ),
        )

        /** Kept to 22 characters so each line fits the Jelly Star's screen. */
        val HELP = listOf(
            "ir          status",
            "ir <remote> open it",
            "ir <r> <btn> send",
            "ir show <r>  codes",
            "ir add <r> <btn> code",
            "ir rm <r> [btn]",
            "ir heli [a|b] syma",
            "e.g. ir add tv power",
            "     nec 04 08",
            "types: nec samsung32",
            " sirc rc5 pronto raw",
        )
    }
}

/** What an `ir` line asks for. */
sealed interface IrAction {
    data object Status : IrAction
    data object Help : IrAction

    /** `ir tv`: the remote's buttons, full screen. */
    data class Open(val remote: String) : IrAction
    data class Send(val remote: String, val button: String) : IrAction
    data class Show(val remote: String) : IrAction
    data class Add(val remote: String, val button: String, val code: IrCode) : IrAction
    data class Remove(val remote: String, val button: String?) : IrAction

    /** `ir heli [a|b]`: fly a Syma S107G. */
    data class Heli(val channel: SymaChannel) : IrAction
}

object IrParser {
    /** Reads what follows `ir`. Names are lower-cased so `ir TV Power` finds `tv power`. */
    fun parse(rest: String): Command {
        val words = rest.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val w = words.map { it.lowercase() }
        if (w.isEmpty()) return ir(IrAction.Status)
        return when (w[0]) {
            "help" -> ir(IrAction.Help)
            "heli", "syma" -> when (w.getOrNull(1)) {
                null, "a" -> if (w.size <= 2) ir(IrAction.Heli(SymaChannel.A)) else usage("ir heli [a|b]")
                "b" -> if (w.size == 2) ir(IrAction.Heli(SymaChannel.B)) else usage("ir heli [a|b]")
                else -> usage("ir heli [a|b]")
            }
            "list", "status" -> if (w.size == 1) ir(IrAction.Status) else usage("ir ${w[0]}")
            "show" -> if (w.size == 2) ir(IrAction.Show(w[1])) else usage("ir show <remote>")
            "rm" -> when {
                w.size !in 2..3 -> usage("ir rm <remote> [btn]")
                else -> ir(IrAction.Remove(w[1], w.getOrNull(2)))
            }
            "add" -> {
                if (w.size < 4) return usage("ir add <r> <btn> <code>")
                checkName(w[1])?.let { return Command.Usage(it) }
                checkName(w[2], remote = false)?.let { return Command.Usage(it) }
                try {
                    ir(IrAction.Add(w[1], w[2], IrCodes.parse(words.drop(3).joinToString(" "))))
                } catch (e: IllegalArgumentException) {
                    Command.Usage(e.message ?: "ir: bad code")
                }
            }
            else -> when (w.size) {
                1 -> ir(IrAction.Open(w[0]))
                2 -> ir(IrAction.Send(w[0], w[1]))
                else -> usage("ir <remote> <btn>")
            }
        }
    }

    private fun checkName(name: String, remote: Boolean = true): String? = when {
        !IrRemotes.NAME.matches(name) -> "ir: names: 1-10 of a-z0-9+-_."
        remote && name in IrRemotes.RESERVED -> "ir: '$name' is a command"
        else -> null
    }

    private fun ir(action: IrAction) = Command.Ir(action)
    private fun usage(text: String) = Command.Usage("usage: $text")
}
