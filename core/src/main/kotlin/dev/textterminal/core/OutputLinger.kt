package dev.textterminal.core

/**
 * How long a command's lines stay above the prompt before they clear
 * themselves, so nothing (errors, help pages, confirmations) sits on the home
 * screen forever. Longer output gets more time to read: a one-line reply
 * stays [BASE_MS], the full help page about half a minute.
 */
object OutputLinger {
    /** A one-line error such as "no app matches 'x'". */
    const val ERROR_MS = 4_000L

    /** A one-line reply such as "alarm set for 7:00". */
    const val BASE_MS = 6_000L

    /** Extra reading time for each line after the first. */
    const val PER_LINE_MS = 1_200L

    /** The most any output stays, however long. */
    const val MAX_MS = 30_000L

    /** Milliseconds [lines] stay up; 0 for nothing to show. The echoed command line doesn't count. */
    fun ms(lines: List<OutputLine>): Long {
        val shown = lines.count { it.kind != OutputLine.Kind.ECHO }
        if (shown == 0) return if (lines.isEmpty()) 0 else ERROR_MS
        val base = if (lines.any { it.kind == OutputLine.Kind.ERROR }) ERROR_MS else BASE_MS
        return (base + PER_LINE_MS * (shown - 1)).coerceAtMost(MAX_MS)
    }
}
