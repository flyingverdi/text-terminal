package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutputLingerTest {
    private val echo = OutputLine("> x", OutputLine.Kind.ECHO)
    private fun info(n: Int) = List(n) { OutputLine("line $it", OutputLine.Kind.INFO) }
    private val err = OutputLine("no app matches 'x'", OutputLine.Kind.ERROR)

    @Test
    fun nothingShownLingersNot() = assertEquals(0, OutputLinger.ms(emptyList()))

    @Test
    fun aOneLineErrorIsShort() = assertEquals(OutputLinger.ERROR_MS, OutputLinger.ms(listOf(echo, err)))

    @Test
    fun aOneLineReplyGetsTheBase() = assertEquals(OutputLinger.BASE_MS, OutputLinger.ms(listOf(echo) + info(1)))

    @Test
    fun longerOutputStaysLonger() {
        val one = OutputLinger.ms(listOf(echo) + info(1))
        val five = OutputLinger.ms(listOf(echo) + info(5))
        assertEquals(one + 4 * OutputLinger.PER_LINE_MS, five)
    }

    @Test
    fun anErrorWithAHintGetsTimeForTheHint() =
        assertEquals(OutputLinger.ERROR_MS + OutputLinger.PER_LINE_MS, OutputLinger.ms(listOf(echo, err) + info(1)))

    @Test
    fun theHelpPageStaysLongButNotForever() {
        val help = OutputLinger.ms(listOf(echo) + CommandRunner.HELP.map { OutputLine(it, OutputLine.Kind.INFO) })
        assertTrue(help >= 20_000, "help lingers $help ms")
        assertEquals(OutputLinger.MAX_MS, OutputLinger.ms(listOf(echo) + info(100)))
    }
}
