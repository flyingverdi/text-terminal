package dev.textterminal.core

import kotlin.random.Random

/**
 * The `hack` joke: a made-up "movie hacking" session, played on a green and
 * black screen. Nothing here touches the network or the phone; it is all
 * generated text.
 *
 * The script is plain data so it can be tested without a screen. The app
 * plays it line by line: commands are typed out a character at a time, and a
 * line with [HackLine.replacesPrevious] overwrites the one above it, which is
 * how the progress bars fill up in place.
 */
data class HackLine(
    val text: String,
    val kind: Kind,
    /** Pause before this line appears. */
    val delayMs: Long,
    /** Overwrites the line above it, e.g. the next step of a progress bar. */
    val replacesPrevious: Boolean = false,
) {
    enum class Kind {
        /** Typed out after a `$ ` prompt. */
        COMMAND,
        OUTPUT,

        /** Dimmer filler such as hex dumps. */
        NOISE,
        WARN,

        /** The big finish. */
        GRANTED,
    }
}

object HackScript {
    /** Every line fits the Jelly Star's screen at the hack screen's smaller font. */
    const val WIDTH = 28

    /** Typing speed for COMMAND lines. */
    const val TYPE_MS_PER_CHAR = 35L

    private val defaultTargets = listOf(
        "mainframe", "gibson", "pentagon", "megacorp", "the moon", "area51", "cyberdyne", "the matrix",
    )

    /**
     * A fresh session against [target], or a random famous one when null.
     * The same [random] seed always gives the same script.
     */
    fun generate(target: String?, random: Random = Random.Default): List<HackLine> {
        val name = (target?.trim()?.lowercase()?.ifEmpty { null } ?: defaultTargets.random(random)).take(WIDTH - "target: ".length)
        val host = name.replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "target" }.take(14)
        val ip = List(4) { random.nextInt(1, 255) }.joinToString(".")
        val b = Builder(random)

        b.out("target: $name", 200)
        b.cmd("nmap -sS $ip")
        b.out("scanning $ip ...", 300)
        val ports = listOf(22 to "ssh", 80 to "http", 443 to "https", 1337 to "elite", 3306 to "mysql", 8080 to "proxy")
            .shuffled(random).take(3).sortedBy { it.first }
        ports.forEach { (port, svc) -> b.out("${"$port/tcp".padEnd(9)}open  $svc", 150) }

        b.cmd("ssh root@$host")
        b.warn("permission denied", 400)
        b.cmd("./brute --rockyou")
        b.progress("cracking", 10)
        b.out("pw: ${password(random)}", 200)

        b.cmd("sudo kill firewall")
        b.warn("firewall: offline", 350)
        b.cmd("trace --hops 4")
        repeat(4) { b.out("  hop ${it + 1} ${List(4) { random.nextInt(1, 255) }.joinToString(".")}", 160) }

        b.cmd("./decrypt vault.db")
        repeat(5) { b.noise(hexRow(random)) }
        b.progress("decrypt", 8)

        b.cmd("cat secrets.txt")
        b.out(secrets.random(random), 300)
        b.out("", 300)
        b.granted("ACCESS GRANTED", 500)
        b.granted("you're in. ($host)", 300)
        return b.lines
    }

    /** How long the whole script takes to play, typing included. */
    fun durationMs(script: List<HackLine>): Long =
        script.sumOf { it.delayMs + if (it.kind == HackLine.Kind.COMMAND) it.text.length * TYPE_MS_PER_CHAR else 0 }

    /** `[#####.....]  50%` fits [WIDTH] with a label in front. */
    fun progressBar(label: String, percent: Int): String {
        val filled = percent.coerceIn(0, 100) / 10
        return "${label.padEnd(8)} [${"#".repeat(filled)}${".".repeat(10 - filled)}] ${percent.toString().padStart(3)}%"
    }

    private fun password(random: Random): String {
        val chars = "abcdefghijkmnpqrstuvwxyz0123456789!@#$"
        return String(CharArray(10) { chars[random.nextInt(chars.length)] })
    }

    private fun hexRow(random: Random): String =
        List(5) { random.nextInt(0x10000).toString(16).padStart(4, '0') }.joinToString(" ")

    private val secrets = listOf(
        "the cake is a lie",
        "wifi pw: password123",
        "launch codes: 0000",
        "todo: buy milk",
        "admin is on vacation",
        "it's turtles all the way",
    )

    private class Builder(private val random: Random) {
        val lines = mutableListOf<HackLine>()

        fun cmd(text: String) { lines += HackLine(text, HackLine.Kind.COMMAND, 350) }
        fun out(text: String, delay: Long) { lines += HackLine(text, HackLine.Kind.OUTPUT, delay) }
        fun noise(text: String) { lines += HackLine(text, HackLine.Kind.NOISE, 70) }
        fun warn(text: String, delay: Long) { lines += HackLine(text, HackLine.Kind.WARN, delay) }
        fun granted(text: String, delay: Long) { lines += HackLine(text, HackLine.Kind.GRANTED, delay) }

        /** A bar that climbs to 100% in [steps] uneven jumps, each overwriting the last. */
        fun progress(label: String, steps: Int) {
            val cuts = (List(steps - 1) { random.nextInt(1, 100) } + 100).sorted()
            lines += HackLine(progressBar(label, 0), HackLine.Kind.OUTPUT, 200)
            cuts.forEach { lines += HackLine(progressBar(label, it), HackLine.Kind.OUTPUT, random.nextLong(90, 260), replacesPrevious = true) }
        }
    }
}
