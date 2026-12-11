package dev.textterminal.core

/**
 * Reads Flipper Zero `.ir` files: blocks of `key: value` lines separated by
 * `#` lines, each with a `name` and either a `raw` signal (frequency plus
 * on/off microseconds) or a `parsed` one (protocol, address and command as
 * little-endian hex bytes, e.g. `address: 07 00 00 00`).
 */
object FlipperIr {
    /**
     * The buttons in [text], in file order. A name that appears twice keeps
     * its first signal. Blocks that can't be read are skipped and listed in
     * [Parsed.skipped] so one odd entry doesn't lose the file.
     */
    fun parse(text: String): Parsed {
        val buttons = linkedMapOf<String, IrCode>()
        val skipped = mutableListOf<String>()
        blocks(text).forEach { block ->
            val name = block["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            try {
                val code = code(block)
                IrCodes.check(code)
                buttons.putIfAbsent(name, code)
            } catch (e: IllegalArgumentException) {
                skipped += name
            }
        }
        return Parsed(buttons.map { (n, c) -> IrButton(n, c) }, skipped)
    }

    data class Parsed(val buttons: List<IrButton>, val skipped: List<String>)

    private fun blocks(text: String): List<Map<String, String>> {
        val out = mutableListOf<Map<String, String>>()
        var current = mutableMapOf<String, String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("#")) {
                if (current.isNotEmpty()) out += current
                current = mutableMapOf()
                continue
            }
            val key = line.substringBefore(':', "").trim()
            if (key.isNotEmpty()) current[key.lowercase()] = line.substringAfter(':').trim()
        }
        if (current.isNotEmpty()) out += current
        return out
    }

    private fun code(block: Map<String, String>): IrCode = when (block["type"]?.lowercase()) {
        "raw" -> {
            val freq = block["frequency"]?.toIntOrNull() ?: throw IllegalArgumentException("no frequency")
            val times = block["data"].orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .map { it.toIntOrNull()?.takeIf { n -> n > 0 } ?: throw IllegalArgumentException("bad time") }
            // A pattern ends on "on"; Flipper files often end with the gap after it.
            IrCode.Raw(freq, if (times.size % 2 == 0) times.dropLast(1) else times)
        }
        "parsed" -> {
            val addr = bytes(block["address"])
            val cmd = bytes(block["command"])
            IrCodes.parse("${block["protocol"].orEmpty()} ${"%x".format(addr)} ${"%x".format(cmd)}")
        }
        else -> throw IllegalArgumentException("unknown type")
    }

    /** `07 00 00 00` is 7: Flipper writes the low byte first. */
    private fun bytes(text: String?): Int {
        val b = text.orEmpty().trim().split(Regex("\\s+")).map { it.toIntOrNull(16) ?: throw IllegalArgumentException("bad hex") }
        return b.foldIndexed(0) { i, acc, v -> acc or (v shl (8 * i)) }
    }
}
