package dev.textterminal.core

/**
 * The status bar's hidden icons. Android's SystemUI reads a comma-separated
 * list of icon "slots" from the secure setting `icon_blacklist` and leaves
 * those icons out of the top bar. Some phones ignore it for certain slots.
 */
object StatusIcons {
    /** What SystemUI hides when the setting has never been written. */
    val DEFAULT_HIDDEN: Set<String> = setOf("rotate", "headset")

    /** Friendly names typed at the prompt, mapped to SystemUI slot names. */
    private val aliases = mapOf(
        "alarm" to "alarm_clock",
        "bt" to "bluetooth",
        "cell" to "mobile",
        "data" to "mobile",
        "signal" to "mobile",
        "plane" to "airplane",
        "dnd" to "zen",
        "gps" to "location",
        "work" to "managed_profile",
        "speaker" to "speakerphone",
        "saver" to "data_saver",
        "record" to "screen_record",
    )

    /** Slots worth suggesting; any other slot name is passed through as typed. */
    val KNOWN = listOf(
        "alarm_clock", "airplane", "bluetooth", "cast", "clock", "data_saver",
        "headset", "hotspot", "location", "managed_profile", "mobile", "nfc",
        "rotate", "screen_record", "speakerphone", "volume", "vpn", "wifi", "zen",
    )

    /** The slot for a typed name: an alias, or the name itself. */
    fun slot(name: String): String {
        val n = name.trim().lowercase()
        return aliases[n] ?: n
    }

    /** Reads the setting's value; null means it was never set. */
    fun parse(value: String?): Set<String> =
        value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: DEFAULT_HIDDEN

    /** Packs [words] into lines of at most [width] characters. */
    fun wrap(words: List<String>, width: Int = 22): List<String> = words.fold(mutableListOf<String>()) { lines, w ->
        val last = lines.lastOrNull()
        if (last != null && last.length + 1 + w.length <= width) lines[lines.size - 1] = "$last $w" else lines += w
        lines
    }

    /** The value to store for [slots]. */
    fun format(slots: Set<String>): String = slots.sorted().joinToString(",")

    val HELP = listOf(
        "icon       hidden ones",
        "icon hide <name>",
        "icon show <name>",
        "icon reset  default",
        "icon names  slot list",
    )

    /** Shown when the launcher may not change secure settings yet. */
    fun grantLines(packageName: String): List<String> = listOf(
        "icon: needs a one-time",
        "grant from a computer:",
        "adb shell pm grant",
    ) + splitAtDots(packageName) + listOf(
        "android.permission.",
        "WRITE_SECURE_SETTINGS",
    )

    /** `dev.textterminal.launcher` as `dev.textterminal.` and `launcher`, so each piece fits 22 characters. */
    private fun splitAtDots(name: String): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (part in name.split('.').let { p -> p.mapIndexed { i, s -> if (i < p.lastIndex) "$s." else s } }) {
            if (line.isNotEmpty() && line.length + part.length > PromptText.WIDTH) {
                out += line
                line = ""
            }
            line += part
        }
        if (line.isNotEmpty()) out += line
        return out
    }
}

sealed interface IconAction {
    data object List : IconAction
    data object Names : IconAction
    data object Help : IconAction
    data object Reset : IconAction

    /** Hide or show the given slots (already mapped from aliases). */
    data class Set(val hide: Boolean, val slots: kotlin.collections.List<String>) : IconAction
}

object IconParser {
    const val USAGE = "usage: icon hide|show <name>"

    fun parse(arg: String): Command {
        val words = arg.trim().lowercase().split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return Command.Icon(IconAction.List)
        val rest = words.drop(1)
        return when (words[0]) {
            "list", "ls" -> if (rest.isEmpty()) Command.Icon(IconAction.List) else Command.Usage(USAGE)
            "names" -> Command.Icon(IconAction.Names)
            "help" -> Command.Icon(IconAction.Help)
            "reset" -> Command.Icon(IconAction.Reset)
            "hide", "off" -> toggle(true, rest)
            "show", "on" -> toggle(false, rest)
            else -> Command.Usage(USAGE)
        }
    }

    private fun toggle(hide: Boolean, names: List<String>): Command =
        if (names.isEmpty()) Command.Usage(USAGE) else Command.Icon(IconAction.Set(hide, names.map(StatusIcons::slot).distinct()))
}
