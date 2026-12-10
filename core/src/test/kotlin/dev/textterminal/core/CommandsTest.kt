package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class FakeActions : LauncherActions {
    val calls = mutableListOf<String>()
    override fun launch(app: AppEntry) { calls += "launch ${app.label}" }
    override fun uninstall(app: AppEntry) { calls += "uninstall ${app.label}" }
    override fun showInfo(app: AppEntry) { calls += "info ${app.label}" }
    override fun openSettings() { calls += "settings" }
}

private fun app(label: String, removable: Boolean = true) = AppEntry(label, "pkg.$label", "Main", removable)

private val apps = listOf(app("Bandcamp"), app("Calculator"), app("Camera"), app("Maps"), app("Phone", removable = false))

class CommandParserTest {
    @Test
    fun plainTextIsASearch() {
        assertEquals(Command.Search("cam"), CommandParser.parse("cam"))
    }

    @Test
    fun rmAndUninstallAreRemove() {
        assertEquals(Command.OnApp(AppVerb.REMOVE, "camera"), CommandParser.parse("rm camera"))
        assertEquals(Command.OnApp(AppVerb.REMOVE, "camera"), CommandParser.parse("uninstall camera"))
    }

    @Test
    fun commandNamesIgnoreCaseAndExtraSpaces() {
        assertEquals(Command.OnApp(AppVerb.INFO, "google maps"), CommandParser.parse("  INFO   google maps "))
    }

    @Test
    fun appCommandWithoutTargetHasEmptyTarget() {
        assertEquals(Command.OnApp(AppVerb.REMOVE, ""), CommandParser.parse("rm"))
    }

    @Test
    fun noArgumentCommands() {
        assertEquals(Command.Help, CommandParser.parse("help"))
        assertEquals(Command.Clear, CommandParser.parse("clear"))
        assertEquals(Command.Settings, CommandParser.parse("Settings"))
    }

    @Test
    fun noArgumentCommandWithExtraWordsIsASearch() {
        assertEquals(Command.Search("help desk"), CommandParser.parse("help desk"))
    }

    @Test
    fun wordsThatOnlyStartLikeCommandsAreSearches() {
        assertEquals(Command.Search("rmusic"), CommandParser.parse("rmusic"))
        assertEquals(Command.Search("information"), CommandParser.parse("information"))
    }

    @Test
    fun filterTextIsTheCommandTarget() {
        assertEquals("cam", CommandParser.filterText("rm cam"))
        assertEquals("cam", CommandParser.filterText("cam"))
        assertEquals("", CommandParser.filterText("help"))
    }
}

class ResolveAppTest {
    @Test
    fun exactNameWinsOverOtherMatches() {
        val list = listOf(app("Maps"), app("Maps Go"))
        assertEquals(Resolution.Found(list[0]), resolveApp(list, "maps"))
    }

    @Test
    fun singlePartialMatchIsFound() {
        assertEquals(Resolution.Found(apps[3]), resolveApp(apps, "map"))
    }

    @Test
    fun severalMatchesAreAmbiguous() {
        val r = resolveApp(apps, "cam")
        assertIs<Resolution.Ambiguous>(r)
        assertEquals(listOf("Camera", "Bandcamp"), r.matches.map { it.label })
    }

    @Test
    fun noMatchAndMissingName() {
        assertEquals(Resolution.NotFound, resolveApp(apps, "xyz"))
        assertEquals(Resolution.Missing, resolveApp(apps, "  "))
    }
}

class CommandRunnerTest {
    private val actions = FakeActions()
    private val runner = CommandRunner(actions)

    private fun texts(r: CommandRunner.Result) = r.lines.map { it.text }

    @Test
    fun searchOpensTopMatchSilently() {
        val r = runner.run("cam", apps)
        assertEquals(listOf("launch Camera"), actions.calls)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun searchWithNoMatchPrintsAnError() {
        val r = runner.run("xyz", apps)
        assertEquals(listOf("> xyz", "no app matches 'xyz'"), texts(r))
        assertEquals(OutputLine.Kind.ERROR, r.lines[1].kind)
        assertTrue(actions.calls.isEmpty())
    }

    @Test
    fun emptyLineDoesNothing() {
        assertTrue(runner.run("   ", apps).lines.isEmpty())
        assertTrue(actions.calls.isEmpty())
    }

    @Test
    fun rmAsksAndroidToUninstall() {
        val r = runner.run("rm calc", apps)
        assertEquals(listOf("uninstall Calculator"), actions.calls)
        assertEquals(listOf("> rm calc", "rm: asked Android to remove 'Calculator', confirm on screen"), texts(r))
    }

    @Test
    fun rmRefusesSystemApps() {
        val r = runner.run("rm phone", apps)
        assertTrue(actions.calls.isEmpty())
        assertEquals("rm: cannot remove 'Phone': system app", texts(r).last())
        assertEquals(OutputLine.Kind.ERROR, r.lines.last().kind)
    }

    @Test
    fun rmWithSeveralMatchesListsThemAndDoesNothing() {
        val r = runner.run("rm cam", apps)
        assertTrue(actions.calls.isEmpty())
        assertEquals("rm: 'cam' matches 2 apps: Camera, Bandcamp", texts(r)[1])
    }

    @Test
    fun rmWithoutNameExplainsUsage() {
        val r = runner.run("rm", apps)
        assertEquals("rm: missing app name (try: rm camera)", texts(r)[1])
    }

    @Test
    fun rmWithUnknownName() {
        assertEquals("rm: no app matches 'xyz'", texts(runner.run("rm xyz", apps))[1])
    }

    @Test
    fun openAndInfo() {
        runner.run("open maps", apps)
        runner.run("info maps", apps)
        assertEquals(listOf("launch Maps", "info Maps"), actions.calls)
    }

    @Test
    fun settingsOpensAndroidSettings() {
        runner.run("settings", apps)
        assertEquals(listOf("settings"), actions.calls)
    }

    @Test
    fun clearAsksToWipeTheLog() {
        val r = runner.run("clear", apps)
        assertTrue(r.clear)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun helpPrintsEveryLineAndFitsTheScreen() {
        val r = runner.run("help", apps)
        assertEquals(listOf("> help") + CommandRunner.HELP, texts(r))
        CommandRunner.HELP.forEach { assertTrue(it.length <= 34, "too wide: $it") }
    }

    @Test
    fun tapWithCommandTypedRunsItOnTheTappedApp() {
        val r = runner.runOnTap("rm ", apps[2])
        assertEquals(listOf("uninstall Camera"), actions.calls)
        assertEquals("> rm Camera", texts(r)[0])
    }

    @Test
    fun tapWithoutCommandOpensTheApp() {
        runner.runOnTap("cam", apps[2])
        assertEquals(listOf("launch Camera"), actions.calls)
    }
}
