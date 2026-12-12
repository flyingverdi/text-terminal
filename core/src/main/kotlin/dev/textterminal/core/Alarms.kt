package dev.textterminal.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A new alarm for the Clock app. Empty [days] means it rings once. */
data class AlarmSpec(val hour: Int, val minute: Int, val days: Set<DayOfWeek> = emptySet(), val label: String? = null)

/** Which alarm `alarm off` turns off. */
sealed interface AlarmTarget {
    data object Next : AlarmTarget
    data object All : AlarmTarget
    data class At(val hour: Int, val minute: Int) : AlarmTarget
    data class Labeled(val label: String) : AlarmTarget
}

object AlarmParser {
    /** `6:30`, `06:30`, `6:30am`, `6:30 pm` (handled by the caller), `6am`, `18:30`, `630am`. 24-hour unless am/pm. */
    fun parseTime(text: String): Pair<Int, Int>? {
        val m = Regex("""(\d{1,2})(?::?(\d{2}))?(am|pm|a|p)?""").matchEntire(text.lowercase()) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        val suffix = m.groupValues[3]
        if (minute > 59) return null
        if (suffix.isEmpty()) {
            if (m.groupValues[2].isEmpty()) return null // a bare "6" is too ambiguous
            if (hour > 23) return null
        } else {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (suffix.startsWith("p")) 12 else 0
        }
        return hour to minute
    }

    private val dayNames = mapOf(
        "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY, "sat" to DayOfWeek.SATURDAY, "sun" to DayOfWeek.SUNDAY,
    )
    private val fullDayNames = DayOfWeek.entries.associateBy { it.name.lowercase() }
    private val weekdays = DayOfWeek.entries.take(5).toSet()
    private val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    /** `daily`, `weekdays`, `weekends`, `mon,wed,fri`, `mon-fri`, `sat-sun`; null if not a day list. */
    fun parseDays(text: String): Set<DayOfWeek>? {
        val t = text.lowercase()
        when (t) {
            "daily", "everyday" -> return DayOfWeek.entries.toSet()
            "weekdays" -> return weekdays
            "weekends", "weekend" -> return weekend
        }
        run {
            val days = mutableSetOf<DayOfWeek>()
            for (part in t.split(',')) {
                val range = part.split('-')
                val ends = range.map { dayNames[it] ?: fullDayNames[it] ?: return null }
                if (ends.size == 1) {
                    days += ends[0]
                } else if (ends.size == 2) {
                    var d = ends[0]
                    while (true) {
                        days += d
                        if (d == ends[1]) break
                        d = d.plus(1)
                    }
                } else {
                    return null
                }
            }
            return days.takeIf { it.isNotEmpty() }
        }
    }

    /** Parses what follows `alarm `. */
    fun parse(arg: String): Command {
        val words = arg.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return Command.Alarm(AlarmAction.ShowNext)
        when (words[0].lowercase()) {
            "list", "ls" -> return Command.Alarm(AlarmAction.List)
            "help", "?" -> return Command.Alarm(AlarmAction.Help)
            "snooze" -> return Command.Alarm(AlarmAction.Snooze)
            "off", "dismiss", "rm" -> return parseOff(words.drop(1))
        }
        // alarm <time> [am|pm] [days] [label...]
        var rest = words
        var timeText = rest[0]
        rest = rest.drop(1)
        if (rest.firstOrNull()?.lowercase() in setOf("am", "pm")) {
            timeText += rest[0]
            rest = rest.drop(1)
        }
        val (hour, minute) = parseTime(timeText) ?: return Command.Usage(USAGE)
        val days = rest.firstOrNull()?.let(::parseDays)
        if (days != null) rest = rest.drop(1)
        val label = rest.joinToString(" ").ifEmpty { null }
        return Command.Alarm(AlarmAction.Set(AlarmSpec(hour, minute, days.orEmpty(), label)))
    }

    private fun parseOff(words: List<String>): Command {
        if (words.isEmpty() || words[0].equals("next", true)) return Command.Alarm(AlarmAction.Off(AlarmTarget.Next))
        if (words.size == 1 && words[0].equals("all", true)) return Command.Alarm(AlarmAction.Off(AlarmTarget.All))
        val joined = words.joinToString("")
        parseTime(joined)?.let { (h, m) -> return Command.Alarm(AlarmAction.Off(AlarmTarget.At(h, m))) }
        return Command.Alarm(AlarmAction.Off(AlarmTarget.Labeled(words.joinToString(" "))))
    }

    const val USAGE = "usage: alarm 6:30am [days] [label]"

    /** Examples for `alarm help`, each at most 22 characters. */
    val HELP = listOf(
        "alarm       next alarm",
        "alarm 7am   once",
        "alarm 6:30am weekdays",
        "alarm 9pm sat gym",
        "alarm list  open Clock",
        "alarm off   next one",
        "alarm off 7am|gym|all",
        "alarm snooze ringing",
    )

    private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val dateFormat = DateTimeFormatter.ofPattern("M/d", Locale.US)

    fun formatTime(hour: Int, minute: Int): String = LocalDateTime.of(2000, 1, 1, hour, minute).format(timeFormat)

    /**
     * `6:30 AM today`, `6:30 AM tmrw`, `6:30 AM Thu` within the week, else
     * `6:30 AM 12/24`; short enough that `next: ` plus this fits 22 characters.
     */
    fun formatNext(at: LocalDateTime, today: LocalDate): String {
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, at.toLocalDate())
        val day = when (days) {
            0L -> "today"
            1L -> "tmrw"
            in 2L..6L -> at.format(weekdayFormat)
            else -> at.format(dateFormat)
        }
        return "${at.format(timeFormat)} $day"
    }

    /** `daily`, `weekdays`, `weekends`, or `mon wed fri`. */
    fun formatDays(days: Set<DayOfWeek>): String = when (days) {
        DayOfWeek.entries.toSet() -> "daily"
        weekdays -> "weekdays"
        weekend -> "weekends"
        else -> days.sorted().joinToString(" ") { d -> dayNames.entries.first { it.value == d }.key }
    }
}

sealed interface AlarmAction {
    data object ShowNext : AlarmAction
    data object Help : AlarmAction
    data object List : AlarmAction
    data object Snooze : AlarmAction
    data class Set(val spec: AlarmSpec) : AlarmAction
    data class Off(val target: AlarmTarget) : AlarmAction
}
