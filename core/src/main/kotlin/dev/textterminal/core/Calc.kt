package dev.textterminal.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs

/**
 * The prompt calculator: `calc 2+3*4`, or a bare `2+3*4`.
 *
 * Operators: `+ - * / ^`, `×` `÷` and `x` between numbers, `%` after a
 * number (percent, so `80*15%` is 12), `mod`, brackets and unary minus.
 * Functions: sqrt, cbrt, abs, round, floor, ceil, ln, log (base 10), log2,
 * exp, sin, cos, tan, asin, acos, atan (degrees) and `!` for factorials.
 * Constants: pi, e, and `ans` for the last result.
 */
object Calc {
    sealed interface Outcome {
        data class Value(val value: Double) : Outcome
        data class Error(val message: String) : Outcome
    }

    /** Evaluates [expr]; [ans] is what `ans` stands for. */
    fun eval(expr: String, ans: Double = 0.0): Outcome = try {
        val v = Parser(tokenize(expr), ans).parseAll()
        when {
            v.isNaN() -> Outcome.Error("not a number")
            v.isInfinite() -> Outcome.Error("too big")
            else -> Outcome.Value(if (v == 0.0) 0.0 else v) // no "-0"
        }
    } catch (e: CalcException) {
        Outcome.Error(e.message ?: "bad expression")
    }

    /**
     * True when a line typed at the prompt is plainly arithmetic, such as
     * `12*4` or `(3+4)/2`, so Enter works it out instead of searching for an
     * app. It needs a digit and an operator between two values, so app names
     * like `2048` or `9GAG` are still searches. `ans*2` counts too.
     */
    fun looksLikeMath(text: String): Boolean {
        // `ans*2` carries on from the last result.
        val t = text.trim().let { if (it.startsWith("ans", ignoreCase = true)) "0" + it.drop(3) else it }
        if (t.isEmpty() || !t.any(Char::isDigit)) return false
        if (!t.all { it.isDigit() || it in BARE_CHARS }) return false
        if (!(t[0].isDigit() || t[0] in "(.-")) return false
        return Regex("""[\d.)%!]\s*[-+*/^×÷x]\s*[-\d.(]""").containsMatchIn(t)
    }

    private const val BARE_CHARS = " .+-*/^()%×÷x!"

    /** At most 22 characters: `= 14`, `= 1,234,567`, `= 1.2345678e+15`. */
    fun format(v: Double): String {
        if (v == 0.0) return "0"
        val a = abs(v)
        if (a >= 1e12 || a < 1e-6) return scientific(v)
        val bd = BigDecimal(v).round(MathContext(12, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val plain = bd.toPlainString()
        val neg = plain.startsWith("-")
        val digits = plain.removePrefix("-")
        val whole = digits.substringBefore('.')
        val frac = digits.substringAfter('.', "")
        val grouped = whole.reversed().chunked(3).joinToString(",").reversed()
        val out = (if (neg) "-" else "") + grouped + if (frac.isEmpty()) "" else ".$frac"
        return if (out.length <= 20) out else scientific(v)
    }

    private fun scientific(v: Double): String {
        val bd = BigDecimal(v).round(MathContext(9, RoundingMode.HALF_EVEN))
        val exp = bd.precision() - bd.scale() - 1
        val mant = bd.movePointLeft(exp).stripTrailingZeros().toPlainString()
        return mant + "e" + (if (exp >= 0) "+" else "") + exp
    }

    val HELP = listOf(
        "calc 2+3*4  or just",
        "  type 2+3*4, Enter",
        "+ - * / ^ ( ) mod !",
        "80*15%  = 12",
        "sqrt cbrt abs round",
        "floor ceil ln log",
        "log2 exp",
        "sin cos tan asin acos",
        "atan (in degrees)",
        "pi e ans(last result)",
    )

    // --- tokenizer ---

    private class CalcException(message: String) : Exception(message)

    private sealed interface Tok {
        data class Num(val v: Double) : Tok
        data class Word(val w: String) : Tok
        data class Op(val c: Char) : Tok
    }

    private fun tokenize(s: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() || c == ',' && i + 1 < s.length && s[i + 1].isDigit() && out.lastOrNull() is Tok.Num -> {
                    // A comma between digits is a thousands separator: 1,000.
                    if (c == ',') {
                        val prev = out.removeAt(out.size - 1) as Tok.Num
                        val start = i + 1
                        var j = start
                        while (j < s.length && s[j].isDigit()) j++
                        if (j - start != 3) throw CalcException("bad number")
                        out += Tok.Num((prev.v.toLong().toString() + s.substring(start, j)).toDouble())
                        i = j
                        continue
                    }
                    i++
                }
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    if (i < s.length && (s[i] == 'e' || s[i] == 'E') &&
                        i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] in "+-" && i + 2 < s.length && s[i + 2].isDigit())
                    ) {
                        i += 2
                        while (i < s.length && s[i].isDigit()) i++
                    }
                    val text = s.substring(start, i)
                    out += Tok.Num(text.toDoubleOrNull() ?: throw CalcException("bad number '$text'"))
                }
                c.isLetter() -> {
                    val start = i
                    while (i < s.length && s[i].isLetter()) i++
                    var w = s.substring(start, i).lowercase()
                    if (w == "log" && i < s.length && s[i] == '2' && (i + 1 == s.length || !s[i + 1].isDigit())) {
                        w = "log2"
                        i++
                    }
                    // `x` is "times": 3x4, 3 x 4.
                    out += if (w == "x") Tok.Op('*') else Tok.Word(w)
                }
                c in "+-*/^()%!" -> { out += Tok.Op(c); i++ }
                c == '×' -> { out += Tok.Op('*'); i++ }
                c == '÷' -> { out += Tok.Op('/'); i++ }
                c == '−' -> { out += Tok.Op('-'); i++ }
                else -> throw CalcException("can't use '$c'")
            }
        }
        if (out.isEmpty()) throw CalcException("nothing to work out")
        return out
    }

    // --- recursive descent parser ---

    private class Parser(private val toks: List<Tok>, private val ans: Double) {
        private var pos = 0
        private fun peek() = toks.getOrNull(pos)
        private fun isOp(c: Char) = (peek() as? Tok.Op)?.c == c
        private fun isWord(w: String) = (peek() as? Tok.Word)?.w == w

        fun parseAll(): Double {
            val v = expr()
            if (pos < toks.size) throw CalcException(unexpected())
            return v
        }

        private fun unexpected(): String = when (val t = peek()) {
            null -> "unfinished"
            is Tok.Op -> if (t.c == ')') "unmatched ')'" else "unexpected '${t.c}'"
            is Tok.Num -> "missing operator"
            is Tok.Word -> "unknown '${t.w}'"
        }

        // expr := term (('+'|'-') term)*
        private fun expr(): Double {
            var v = term()
            while (true) {
                v = when {
                    isOp('+') -> { pos++; v + term() }
                    isOp('-') -> { pos++; v - term() }
                    else -> return v
                }
            }
        }

        // term := unary (('*'|'/'|mod) unary | implicit-multiply unary)*
        private fun term(): Double {
            var v = unary()
            while (true) {
                v = when {
                    isOp('*') -> { pos++; v * unary() }
                    isOp('/') -> {
                        pos++
                        val d = unary()
                        if (d == 0.0) throw CalcException("divide by zero")
                        v / d
                    }
                    isWord("mod") -> {
                        pos++
                        val d = unary()
                        if (d == 0.0) throw CalcException("divide by zero")
                        v.mod(d)
                    }
                    // 2(3+4), 2pi, (1+2)(3+4)
                    isOp('(') || peek() is Tok.Word && !isWord("mod") -> v * unary()
                    else -> return v
                }
            }
        }

        // unary := ('-'|'+') unary | power
        private fun unary(): Double = when {
            isOp('-') -> { pos++; -unary() }
            isOp('+') -> { pos++; unary() }
            else -> power()
        }

        // power := postfix ('^' unary)?   (right associative, -2^2 = -4)
        private fun power(): Double {
            val base = postfix()
            if (isOp('^')) {
                pos++
                return Math.pow(base, unary())
            }
            return base
        }

        // postfix := atom ('%' | '!')*
        private fun postfix(): Double {
            var v = atom()
            while (true) {
                v = when {
                    isOp('%') -> { pos++; v / 100 }
                    isOp('!') -> { pos++; factorial(v) }
                    else -> return v
                }
            }
        }

        private fun atom(): Double {
            when (val t = peek()) {
                is Tok.Num -> { pos++; return t.v }
                is Tok.Op -> {
                    if (t.c != '(') throw CalcException(unexpected())
                    pos++
                    val v = expr()
                    if (isOp(')')) pos++ else if (peek() != null) throw CalcException(unexpected())
                    // A missing ')' at the end is forgiven: sqrt(2 works.
                    return v
                }
                is Tok.Word -> {
                    pos++
                    CONSTANTS[t.w]?.let { return it }
                    if (t.w == "ans") return ans
                    val f = FUNCTIONS[t.w] ?: throw CalcException("unknown '${t.w}'")
                    if (peek() == null) throw CalcException("${t.w} needs a value")
                    // sin(30)^2 squares the sine; sin -30 works without brackets.
                    return f(if (isOp('-')) { pos++; -atom() } else atom())
                }
                null -> throw CalcException("unfinished")
            }
        }

        private fun factorial(v: Double): Double {
            if (v < 0 || v != Math.floor(v)) throw CalcException("! needs a whole number")
            if (v > 170) throw CalcException("too big")
            var r = 1.0
            for (i in 2..v.toInt()) r *= i
            return r
        }
    }

    private val CONSTANTS = mapOf("pi" to Math.PI, "π" to Math.PI, "e" to Math.E)

    private fun deg(f: (Double) -> Double): (Double) -> Double = { x -> clean(f(Math.toRadians(x))) }
    private fun toDeg(f: (Double) -> Double): (Double) -> Double = { x -> Math.toDegrees(f(x)) }

    /** sin(180) is 1.2e-16 in floating point; call that 0. */
    private fun clean(v: Double) = if (abs(v) < 1e-12) 0.0 else v

    private fun positive(name: String, f: (Double) -> Double): (Double) -> Double = { x ->
        if (x <= 0) throw CalcException("$name needs a value > 0")
        f(x)
    }

    private val FUNCTIONS: Map<String, (Double) -> Double> = mapOf(
        "sqrt" to { x -> if (x < 0) throw CalcException("sqrt of a negative") else Math.sqrt(x) },
        "cbrt" to Math::cbrt,
        "abs" to { x -> abs(x) },
        "round" to { x -> Math.round(x).toDouble() },
        "floor" to Math::floor,
        "ceil" to Math::ceil,
        "ln" to positive("ln", Math::log),
        "log" to positive("log", Math::log10),
        "log2" to positive("log2") { Math.log(it) / Math.log(2.0) },
        "exp" to Math::exp,
        "sin" to deg(Math::sin),
        "cos" to deg(Math::cos),
        "tan" to { x ->
            if (abs((x - 90).mod(180.0)) < 1e-9) throw CalcException("tan of ${format(x)} is undefined")
            clean(Math.tan(Math.toRadians(x)))
        },
        "asin" to toDeg(Math::asin),
        "acos" to toDeg(Math::acos),
        "atan" to toDeg(Math::atan),
    )
}
