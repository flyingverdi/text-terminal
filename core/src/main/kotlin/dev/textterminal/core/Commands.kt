package dev.textterminal.core

/**
 * What the launcher can do to the phone. The Android app implements this;
 * tests use a fake that records calls.
 */
interface LauncherActions {
    fun launch(app: AppEntry)

    /** Asks Android to uninstall [app]. Android shows its own confirmation. */
    fun uninstall(app: AppEntry)
    fun showInfo(app: AppEntry)
    fun openSettings()
}

/** One line printed above the prompt. */
data class OutputLine(val text: String, val kind: Kind) {
    enum class Kind { ECHO, INFO, ERROR }
}

/** A parsed prompt line. */
sealed interface Command {
    /** Not a command: plain text filters the list, and Enter opens the top match. */
    data class Search(val text: String) : Command

    /** A command that acts on one app, such as `rm camera`. */
    data class OnApp(val verb: AppVerb, val target: String) : Command

    data object Settings : Command
    data object Clear : Command
    data object Help : Command
}

enum class AppVerb(val names: List<String>) {
    OPEN(listOf("open")),
    REMOVE(listOf("rm", "uninstall")),
    INFO(listOf("info")),
}

object CommandParser {
    private val noArg = mapOf("settings" to Command.Settings, "clear" to Command.Clear, "help" to Command.Help)
    private val verbs = AppVerb.entries.flatMap { v -> v.names.map { it to v } }.toMap()

    /**
     * Reads the prompt. A line is a command only when its first word is a
     * command name; anything else is a search, so typing an app's name still
     * works as before.
     */
    fun parse(input: String): Command {
        val text = input.trim()
        val word = text.substringBefore(' ').lowercase()
        val rest = text.substringAfter(' ', missingDelimiterValue = "").trim()
        verbs[word]?.let { return Command.OnApp(it, rest) }
        if (rest.isEmpty()) noArg[word]?.let { return it }
        return Command.Search(text)
    }

    /**
     * The text the app list should be filtered by while typing. For `rm cam`
     * that is `cam`, so the list shows which apps the command would hit.
     */
    fun filterText(input: String): String = when (val c = parse(input)) {
        is Command.Search -> c.text
        is Command.OnApp -> c.target
        else -> ""
    }
}

/** Finds the one app a command names. */
sealed interface Resolution {
    data class Found(val app: AppEntry) : Resolution
    data object Missing : Resolution
    data object NotFound : Resolution
    data class Ambiguous(val matches: List<AppEntry>) : Resolution
}

fun resolveApp(apps: List<AppEntry>, target: String): Resolution {
    val t = target.trim()
    if (t.isEmpty()) return Resolution.Missing
    apps.filter { it.label.equals(t, ignoreCase = true) }.let { if (it.size == 1) return Resolution.Found(it[0]) }
    val matches = AppFilter.filter(apps, t)
    return when (matches.size) {
        0 -> Resolution.NotFound
        1 -> Resolution.Found(matches[0])
        else -> Resolution.Ambiguous(matches)
    }
}

/**
 * Runs prompt lines. Returns what to print; the caller keeps the output log.
 */
class CommandRunner(private val actions: LauncherActions) {
    /** Result of running a line. [clear] means wipe the log before adding [lines]. */
    data class Result(val lines: List<OutputLine>, val clear: Boolean = false)

    fun run(input: String, apps: List<AppEntry>): Result {
        val echo = OutputLine("> ${input.trim()}", OutputLine.Kind.ECHO)
        return when (val c = CommandParser.parse(input)) {
            is Command.Search -> {
                if (c.text.isEmpty()) return Result(emptyList())
                val top = AppFilter.filter(apps, c.text).firstOrNull()
                if (top == null) {
                    Result(listOf(echo, error("no app matches '${c.text}'")))
                } else {
                    actions.launch(top)
                    Result(emptyList())
                }
            }
            is Command.OnApp -> when (val r = resolveApp(apps, c.target)) {
                is Resolution.Found -> Result(listOf(echo) + apply(c.verb, r.app))
                Resolution.Missing -> Result(listOf(echo, error("${c.verb.names[0]}: missing app name (try: ${c.verb.names[0]} camera)")))
                Resolution.NotFound -> Result(listOf(echo, error("${c.verb.names[0]}: no app matches '${c.target}'")))
                is Resolution.Ambiguous -> Result(
                    listOf(
                        echo,
                        error("${c.verb.names[0]}: '${c.target}' matches ${r.matches.size} apps: ${r.matches.take(4).joinToString(", ") { it.label }}${if (r.matches.size > 4) ", …" else ""}"),
                        info("type more of the name, or tap the app"),
                    ),
                )
            }
            Command.Settings -> {
                actions.openSettings()
                Result(listOf(echo))
            }
            Command.Clear -> Result(emptyList(), clear = true)
            Command.Help -> Result(listOf(echo) + HELP.map(::info))
        }
    }

    /**
     * Runs the typed command on a tapped app. `rm ` then tapping Camera
     * removes Camera; with no command typed, a tap opens the app.
     */
    fun runOnTap(input: String, app: AppEntry): Result {
        val c = CommandParser.parse(input)
        if (c !is Command.OnApp) {
            actions.launch(app)
            return Result(emptyList())
        }
        val echo = OutputLine("> ${c.verb.names[0]} ${app.label}", OutputLine.Kind.ECHO)
        return Result(listOf(echo) + apply(c.verb, app))
    }

    private fun apply(verb: AppVerb, app: AppEntry): List<OutputLine> = when (verb) {
        AppVerb.OPEN -> {
            actions.launch(app)
            emptyList()
        }
        AppVerb.INFO -> {
            actions.showInfo(app)
            emptyList()
        }
        AppVerb.REMOVE -> if (!app.removable) {
            listOf(error("rm: cannot remove '${app.label}': system app"))
        } else {
            actions.uninstall(app)
            listOf(info("rm: asked Android to remove '${app.label}', confirm on screen"))
        }
    }

    private fun info(text: String) = OutputLine(text, OutputLine.Kind.INFO)
    private fun error(text: String) = OutputLine(text, OutputLine.Kind.ERROR)

    companion object {
        /** Kept under 34 characters so each line fits the Jelly Star's screen. */
        val HELP = listOf(
            "<text>      filter; enter opens",
            "open <app>  open an app",
            "rm <app>    uninstall an app",
            "info <app>  app info page",
            "settings    android settings",
            "clear       clear output",
            "help        this help",
            "tip: 'rm ' then tap an app",
        )
    }
}
