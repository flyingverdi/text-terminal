package dev.textterminal.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class HackTest {
    private fun scripts() = (0 until 200).map { HackScript.generate(if (it % 2 == 0) null else "target $it", Random(it)) }

    @Test
    fun sameSeedGivesTheSameScript() {
        assertEquals(HackScript.generate("nasa", Random(7)), HackScript.generate("nasa", Random(7)))
        assertNotEquals(HackScript.generate("nasa", Random(7)), HackScript.generate("nasa", Random(8)))
    }

    @Test
    fun everyLineFitsTheScreen() {
        scripts().flatten().forEach { line ->
            val shown = if (line.kind == HackLine.Kind.COMMAND) "$ ${line.text}" else line.text
            assertTrue(shown.length <= HackScript.WIDTH, "too wide: '$shown'")
        }
    }

    @Test
    fun longTargetsAreCutToFit() {
        val script = HackScript.generate("x".repeat(80), Random(1))
        assertTrue(script.all { it.text.length <= HackScript.WIDTH })
    }

    @Test
    fun namesTheTargetAndEndsWithAccessGranted() {
        val script = HackScript.generate("  NASA ", Random(1))
        assertEquals("target: nasa", script.first().text)
        assertEquals(HackLine.Kind.GRANTED, script.last().kind)
        assertTrue(script.any { it.text == "ACCESS GRANTED" })
        assertTrue(script.any { it.kind == HackLine.Kind.COMMAND && it.text == "ssh root@nasa" })
    }

    @Test
    fun noTargetPicksOne() {
        val first = HackScript.generate(null, Random(3)).first().text
        assertTrue(first.startsWith("target: ") && first.length > "target: ".length)
    }

    @Test
    fun progressBarsClimbToOneHundredInPlace() {
        scripts().forEach { script ->
            script.forEachIndexed { i, line ->
                if (!line.replacesPrevious) return@forEachIndexed
                val prev = script[i - 1].text
                assertEquals(prev.substringBefore('['), line.text.substringBefore('['))
                assertTrue(percent(line.text) >= percent(prev), "went backwards: $prev -> ${line.text}")
            }
            val ends = script.filterIndexed { i, l -> l.replacesPrevious && script.getOrNull(i + 1)?.replacesPrevious != true }
            assertEquals(2, ends.size)
            ends.forEach { assertEquals(100, percent(it.text)) }
        }
    }

    @Test
    fun firstLineNeverReplacesAnything() {
        scripts().forEach { assertFalse(it.first().replacesPrevious) }
    }

    @Test
    fun playsForAboutHalfAMinuteAtMost() {
        scripts().forEach { val ms = HackScript.durationMs(it); assertTrue(ms in 8_000..30_000, "took $ms ms") }
    }

    @Test
    fun progressBarFormat() {
        assertEquals("cracking [..........]   0%", HackScript.progressBar("cracking", 0))
        assertEquals("cracking [#####.....]  57%", HackScript.progressBar("cracking", 57))
        assertEquals("decrypt  [##########] 100%", HackScript.progressBar("decrypt", 100))
    }

    private fun percent(text: String) = text.substringAfter("] ").trim().removeSuffix("%").toInt()
}
