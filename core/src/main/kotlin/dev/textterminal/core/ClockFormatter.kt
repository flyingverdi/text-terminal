package dev.textterminal.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Formats the header clock: 24-hour time and mm/dd/yyyy date, as the spec asks. */
object ClockFormatter {
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val date = DateTimeFormatter.ofPattern("MM/dd/yyyy")

    fun time(now: LocalDateTime): String = now.format(time)

    fun date(now: LocalDateTime): String = now.format(date)

    /** A single terminal-style status line, e.g. `[23:07] 12/09/2026`. */
    fun statusLine(now: LocalDateTime): String = "[${time(now)}] ${date(now)}"
}
