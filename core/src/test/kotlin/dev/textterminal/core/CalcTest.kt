package dev.textterminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CalcTest {
    private fun v(expr: String, ans: Double = 0.0): String {
        val r = Calc.eval(expr, ans)
        assertIs<Calc.Outcome.Value>(r, "$expr -> $r")
        return Calc.format(r.value)
    }

    private fun err(expr: String): String {
        val r = Calc.eval(expr)
        assertIs<Calc.Outcome.Error>(r, "$expr -> $r")
        return r.message
    }

    @Test fun arithmetic() {
        assertEquals("14", v("2+3*4"))
        assertEquals("20", v("(2+3)*4"))
        assertEquals("2.5", v("5/2"))
        assertEquals("-1", v("2-3"))
        assertEquals("0.3", v("0.1+0.2"))
        assertEquals("0.333333333333", v("1/3"))
        assertEquals("1", v("10 mod 3"))
        assertEquals("1,000,000", v("1000*1000"))
        assertEquals("2,000", v("1,000*2"))
        assertEquals("12", v("3x4"))
        assertEquals("12", v("3 × 4"))
        assertEquals("3", v("9 ÷ 3"))
        assertEquals("0", v("-0*5"))
    }

    @Test fun powersAndUnary() {
        assertEquals("1,024", v("2^10"))
        assertEquals("-4", v("-2^2"))
        assertEquals("4", v("(-2)^2"))
        assertEquals("512", v("2^3^2"))
        assertEquals("0.5", v("2^-1"))
        assertEquals("7", v("--7"))
    }

    @Test fun percentAndFactorial() {
        assertEquals("12", v("80*15%"))
        assertEquals("0.5", v("50%"))
        assertEquals("120", v("5!"))
        assertEquals("1", v("0!"))
        assertTrue(err("2.5!").contains("whole"))
    }

    @Test fun functionsAndConstants() {
        assertEquals("4", v("sqrt 16"))
        assertEquals("4", v("sqrt(16)"))
        assertEquals("3", v("cbrt 27"))
        assertEquals("0.5", v("sin 30"))
        assertEquals("0.25", v("sin(30)^2"))
        assertEquals("-0.5", v("sin -30"))
        assertEquals("0", v("cos 90"))
        assertEquals("0", v("sin 180"))
        assertEquals("1", v("tan 45"))
        assertEquals("90", v("asin 1"))
        assertEquals("2", v("log 100"))
        assertEquals("3", v("log2 8"))
        assertEquals("1", v("ln e"))
        assertEquals("3.14159265359", v("pi"))
        assertEquals("6.28318530718", v("2pi"))
        assertEquals("21", v("3(3+4)"))
        assertEquals("3.4", v("round 2.5+0.4"))
        assertEquals("3", v("round(2.5+0.4)"))
        assertEquals("5", v("abs(-5)"))
        assertEquals("4", v("sqrt(16"))
    }

    @Test fun ans() {
        assertEquals("28", v("ans*2", ans = 14.0))
        assertEquals("15", v("ans+1", ans = 14.0))
    }

    @Test fun errors() {
        assertEquals("divide by zero", err("1/0"))
        assertEquals("divide by zero", err("5 mod 0"))
        assertEquals("unknown 'foo'", err("foo+1"))
        assertEquals("unfinished", err("2+"))
        assertEquals("unmatched ')'", err("2)"))
        assertEquals("sqrt of a negative", err("sqrt -4"))
        assertEquals("too big", err("10^400"))
        assertTrue(err("tan 90").contains("undefined"))
        assertTrue(err("2 \$ 3").contains("can't use"))
        assertEquals("nothing to work out", err("   "))
    }

    @Test fun formatFitsTheScreen() {
        assertEquals("1.23456789e+15", Calc.format(1234567890123456.0))
        assertEquals("1e-7", Calc.format(1e-7))
        assertEquals("-1,234,567.89", Calc.format(-1234567.89))
        assertEquals("999,999,999,999", Calc.format(999999999999.0))
        listOf(1.0 / 7, -1e300, 123456789.123456789, -0.000123456789, Math.PI * 1e11, 2.0.pow(60))
            .forEach { assertTrue(("= " + Calc.format(it)).length <= 22, "too wide: ${Calc.format(it)}") }
    }

    @Test fun bareMathDetection() {
        listOf("2+3", "12*4", "(3+4)/2", "100 / 7", "3x4", "-3+4", "5!+1", "50%*80", "2^8", "ans*2", "ANS / 3").forEach {
            assertTrue(Calc.looksLikeMath(it), it)
        }
        listOf("2048", "9gag", "1password", "camera", "x2", "+5", "4", "3x", "", "2 apps", "answer", "ans").forEach {
            assertFalse(Calc.looksLikeMath(it), it)
        }
    }

    @Test fun helpFits() {
        Calc.HELP.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }

    private fun Double.pow(n: Int) = Math.pow(this, n.toDouble())
}
