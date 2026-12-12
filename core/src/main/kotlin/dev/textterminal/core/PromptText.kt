package dev.textterminal.core

/**
 * Fitting text above the prompt to the Jelly Star's screen.
 *
 * The home screen is 240dp wide with 12dp padding each side, and the 15sp
 * monospace font is 9dp a character, so 24 characters fit. Lines are kept to
 * [WIDTH] (22) to leave a margin, and anything longer is wrapped here at word
 * boundaries, with continuation lines indented, instead of being broken
 * wherever the text view runs out of room.
 */
object PromptText {
    const val WIDTH = 22

    private const val INDENT = "  "
    private const val SEPARATORS = "|,./"

    /** [text] cut to [width] characters, ending in `…` when it was longer. */
    fun fit(text: String, width: Int = WIDTH): String = if (text.length <= width) text else text.take(width - 1) + "…"

    /**
     * Splits [text] into lines of at most [width] characters. Breaks at
     * spaces first; a word too long for a line is broken after `|`, `,`,
     * `.` or `/`, and cut only as a last resort. Lines after the first are
     * indented two spaces past the first so they read as one message.
     */
    fun wrap(text: String, width: Int = WIDTH): List<String> {
        if (text.length <= width) return listOf(text)
        val lines = mutableListOf<String>()
        // A line that starts indented keeps its indent, and its continuations go two further in.
        val lead = text.takeWhile { it == ' ' }.take(width / 2)
        val indent = lead + INDENT
        var line = StringBuilder(lead)
        fun room() = width - line.length
        fun flush() {
            if (line.isNotBlank()) lines += line.toString().trimEnd()
            line = StringBuilder(indent)
        }
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            val sep = if (line.isBlank()) "" else " "
            if (sep.length + word.length <= room()) {
                line.append(sep).append(word)
                continue
            }
            // Doesn't fit. A word that fits a fresh line goes onto one; a word
            // too long for any line starts here if it can break early enough.
            var rest = word
            val tooLong = word.length > width - indent.length
            val head = room() - sep.length
            if (line.isNotBlank() && tooLong && head > 0 && word.take(head).any { it in SEPARATORS }) {
                line.append(sep)
            } else if (line.isNotBlank()) {
                flush()
            }
            while (rest.length > room()) {
                val cut = breakPoint(rest, room())
                line.append(rest, 0, cut)
                rest = rest.substring(cut)
                flush()
            }
            line.append(rest)
        }
        if (line.isNotBlank()) lines += line.toString().trimEnd()
        return lines
    }

    /** Where to split [word] so its first part fits in [room]: after a separator if there is one. */
    private fun breakPoint(word: String, room: Int): Int {
        val i = word.substring(0, room.coerceAtMost(word.length)).indexOfLast { it in SEPARATORS }
        return if (i >= 0) i + 1 else room.coerceAtLeast(1)
    }
}
