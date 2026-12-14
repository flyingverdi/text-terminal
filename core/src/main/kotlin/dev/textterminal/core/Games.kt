package dev.textterminal.core

/**
 * Classic text-mode games played in Termux. The launcher only starts them:
 * Termux runs [script], which installs the game's package the first time
 * (so the first run shows `pkg install` working) and then starts it.
 */
data class TermuxGame(
    /** What is typed after `play`, and the Termux session's name. */
    val name: String,
    /** The Termux package that holds it. */
    val pkg: String,
    /** The command that starts it, on Termux's PATH. */
    val command: String,
    /** A few words for the `games` list; name + blurb fit in 22 chars. */
    val blurb: String,
    /** Also runs when typed on its own, without `play`. */
    val bare: Boolean = false,
    /** Other names it answers to. */
    val aliases: List<String> = emptyList(),
) {
    /**
     * The shell script Termux runs with bash -c. Installs [pkg] when
     * [command] is missing, then replaces the shell with the game so
     * quitting the game ends the session.
     */
    val script: String
        get() = """
            if ! command -v $command >/dev/null 2>&1; then
              echo "installing $name..."
              pkg install -y $pkg || { echo "install failed, press enter"; read -r _; exit 1; }
              clear
            fi
            exec $command
        """.trimIndent()
}

object Games {
    val ALL = listOf(
        TermuxGame("nethack", "nethack", "nethack", "the classic", bare = true),
        TermuxGame("crawl", "crawl", "crawl", "stone soup", bare = true, aliases = listOf("dcss", "stonesoup")),
        TermuxGame("angband", "angband", "angband", "tolkien dive", bare = true),
        TermuxGame("brogue", "brogue", "brogue", "26 deep", bare = true),
        TermuxGame("moria", "moria", "moria", "balrog hunt", bare = true, aliases = listOf("umoria")),
        // frotz's zgames menu downloads Zork I-III, Adventure, Hitchhiker's and more.
        TermuxGame("zork", "frotz", "zgames", "infocom etc", bare = true, aliases = listOf("zgames", "frotz")),
        TermuxGame("kitten", "robotfindskitten", "robotfindskitten", "zen", aliases = listOf("robotfindskitten")),
        TermuxGame("tetris", "bastet", "bastet", "blocks", aliases = listOf("bastet")),
        TermuxGame("snake", "nsnake", "nsnake", "worm", aliases = listOf("nsnake")),
        TermuxGame("invaders", "ninvaders", "ninvaders", "shoot aliens", aliases = listOf("ninvaders")),
        TermuxGame("pacman", "myman", "myman", "pac-man", aliases = listOf("myman")),
        TermuxGame("buggy", "moon-buggy", "moon-buggy", "moon drive", aliases = listOf("moon-buggy", "moonbuggy")),
        TermuxGame("greed", "greed", "greed", "eat digits"),
        TermuxGame("2048", "2048-c", "2048", "slide tiles"),
        TermuxGame("sudoku", "nudoku", "nudoku", "sudoku", aliases = listOf("nudoku")),
        TermuxGame("cards", "tty-solitaire", "ttysolitaire", "solitaire", aliases = listOf("solitaire", "klondike")),
    )

    /** The game called [name] (or one of its aliases), ignoring case. */
    fun named(name: String): TermuxGame? {
        val n = name.trim().lowercase()
        return ALL.firstOrNull { it.name == n || n in it.aliases }
    }

    /** The game started by typing just [word], or null. */
    fun bare(word: String): TermuxGame? = ALL.firstOrNull { it.bare && it.name == word.lowercase() }

    /** `games`: one line per game, then how to play one. */
    fun list(): List<String> =
        listOf("play <game> (Termux)") + ALL.map { "${it.name.padEnd(9)}${it.blurb}" } + "first run installs it"
}

/** What happened when a game was asked for. */
enum class GameLaunch {
    STARTED,

    /** Termux isn't installed; its F-Droid page has been opened. */
    NO_TERMUX,

    /** The launcher may not run commands in Termux yet; Android has been asked. */
    NEEDS_PERMISSION,
}
