package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrashReportTest {
    companion object {
        val SAMPLE = """
            2026-12-12 21:41
            main
            java.lang.IllegalStateException: Radar feed returned something that could not be read at all
            	at org.json.JSONObject.<init>(JSONObject.java:12)
            	at dev.textterminal.launcher.RadarSource.fetch(RadarSource.kt:130)
            	at dev.textterminal.launcher.RadarActivity.onCreate(RadarActivity.kt:40)
        """.trimIndent()
    }

    @Test
    fun summaryNamesTheExceptionAndOurFrame() {
        val lines = CrashReport.summary(SAMPLE)
        assertEquals("last crash:", lines.first())
        assertTrue("  2026-12-12 21:41" in lines)
        assertTrue("IllegalStateException" in lines)
        assertTrue("at RadarSource.kt:130" in lines)
        assertEquals("crash clear: forget it", lines.last())
        lines.forEach { assertTrue(it.length <= PromptText.WIDTH, "too wide: $it") }
    }

    @Test
    fun summaryCopesWithNoMessageOrFrame() {
        val lines = CrashReport.summary("2026-12-12 21:41\nmain\njava.lang.OutOfMemoryError\n\tat java.util.Arrays.copyOf(Arrays.java:1)")
        assertEquals(listOf("last crash:", "  2026-12-12 21:41", "OutOfMemoryError", "crash clear: forget it"), lines)
    }

    @Test
    fun aboutFitsAndShowsTheVersion() {
        val lines = About.lines("1.0.0")
        assertEquals("text-terminal 1.0.0", lines.first())
        (lines - About.REPO).forEach { assertTrue(it.length <= PromptText.WIDTH, "too wide: $it") }
        assertEquals("text-terminal dev", About.lines("").first())
    }

    @Test
    fun crashCommands() {
        assertEquals(Command.Crash(clear = false), CommandParser.parse("crash"))
        assertEquals(Command.Crash(clear = true), CommandParser.parse("crash clear"))
        assertEquals(Command.About, CommandParser.parse("about"))
        assertTrue(CommandRunner.HELP.any { it.startsWith("about") })
        assertTrue(CommandRunner.HELP.any { it.startsWith("crash") })
    }
}
