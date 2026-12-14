package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GamesTest {
    private class Fake(var outcome: GameLaunch) : LauncherActions {
        val played = mutableListOf<String>()
        override fun launch(app: AppEntry) { played += "app ${app.label}" }
        override fun uninstall(app: AppEntry) {}
        override fun showInfo(app: AppEntry) {}
        override fun openSettings() {}
        override fun setFlashlight(on: Boolean?): Boolean? = null
        override fun volumePercent() = 0
        override fun setVolumePercent(percent: Int) {}
        override fun brightnessPercent() = 0
        override fun setBrightnessPercent(percent: Int) = Outcome.DONE
        override fun setRinger(mode: RingerMode) = Outcome.DONE
        override fun ledStatus(): List<Pair<String, String>>? = null
        override fun openLedSettings() = false
        override fun startTimer(seconds: Int, label: String?) = false
        override fun showTimers() = false
        override fun nextAlarm(): java.time.LocalDateTime? = null
        override fun setAlarm(spec: AlarmSpec) = false
        override fun showAlarms() = false
        override fun dismissAlarm(target: AlarmTarget) = false
        override fun snoozeAlarm() = false
        override fun playGame(game: TermuxGame): GameLaunch {
            played += game.name
            return outcome
        }
    }

    @Test
    fun namesAndAliases() {
        assertEquals("crawl", Games.named("DCSS")?.name)
        assertEquals("zork", Games.named("frotz")?.name)
        assertEquals("cards", Games.named("solitaire")?.name)
        assertNull(Games.named("minecraft"))
        assertEquals(Games.ALL.size, Games.ALL.map { it.name }.toSet().size)
        val words = Games.ALL.flatMap { listOf(it.name) + it.aliases }
        assertEquals(words.size, words.toSet().size, "a name or alias is used twice")
    }

    @Test
    fun parsing() {
        assertEquals(Command.GameList, CommandParser.parse("games"))
        assertEquals(Command.Play(Games.named("nethack")!!), CommandParser.parse("nethack"))
        assertEquals(Command.Play(Games.named("nethack")!!), CommandParser.parse("play NetHack"))
        assertEquals(Command.Play(Games.named("buggy")!!), CommandParser.parse("play moon-buggy"))
        assertIs<Command.Usage>(CommandParser.parse("play"))
        assertIs<Command.Usage>(CommandParser.parse("play doom"))
        // Only the roguelikes and zork run bare; other names stay app searches.
        assertEquals(Command.Search("snake"), CommandParser.parse("snake"))
        assertEquals(Command.Search("solitaire"), CommandParser.parse("solitaire"))
        assertEquals(Command.Search("nethack x"), CommandParser.parse("nethack x"))
    }

    @Test
    fun outcomes() {
        val fake = Fake(GameLaunch.STARTED)
        val runner = CommandRunner(fake) { 0L }
        assertEquals(listOf("> crawl"), runner.run("crawl", emptyList()).lines.map { it.text })
        fake.outcome = GameLaunch.NO_TERMUX
        assertEquals(listOf("> play zork", "zork: needs Termux", "get it from F-Droid"), runner.run("play zork", emptyList()).lines.map { it.text })
        fake.outcome = GameLaunch.NEEDS_PERMISSION
        assertEquals(listOf("> moria", "moria: allow Termux", "then it starts"), runner.run("moria", emptyList()).lines.map { it.text })
        assertEquals(listOf("crawl", "zork", "moria"), fake.played)
    }

    @Test
    fun listFitsAndNamesEveryGame() {
        val lines = Games.list()
        assertTrue(lines.all { it.length <= PromptText.WIDTH }, lines.filter { it.length > PromptText.WIDTH }.toString())
        for (g in Games.ALL) assertTrue(lines.any { it.startsWith(g.name + " ") }, g.name)
    }

    @Test
    fun scriptInstallsOnceThenRuns() {
        val s = Games.named("zork")!!.script
        assertTrue("command -v zgames" in s)
        assertTrue("pkg install -y frotz" in s)
        assertTrue(s.trimEnd().endsWith("exec zgames"))
    }
}
