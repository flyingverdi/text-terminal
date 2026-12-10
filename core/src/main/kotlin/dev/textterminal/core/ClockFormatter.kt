package dev.textterminal.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Formats the header clock: 12-hour time with AM/PM and mm/dd/yyyy date. */
object ClockFormatter {
    private val time = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)
    private val date = DateTimeFormatter.ofPattern("MM/dd/yyyy")

    fun time(now: LocalDateTime): String = now.format(time)

    fun date(now: LocalDateTime): String = now.format(date)

    /** A single terminal-style status line, e.g. `[11:07 PM] 12/09/2026`. */
    fun statusLine(now: LocalDateTime): String = "[${time(now)}] ${date(now)}"
}
