package dev.textterminal.core

/**
 * `about`: the version, licence and where the data comes from. Every line is
 * kept to [PromptText.WIDTH] so it fits the Jelly Star's screen.
 */
object About {
    const val REPO = "github.com/flyingverdi/text-terminal"

    /** The services and data the launcher and its side apps use, with credit where it is due. */
    val CREDITS = listOf(
        "data from:",
        "wx     Open-Meteo.com",
        "       CC BY 4.0",
        "planes adsb.lol",
        "       airplanes.live",
        "airpt  OurAirports",
        "metar  aviationweather",
        "iss    CelesTrak",
        "planet P. Schlyter",
        "eclips J. Meeus",
        "meteor IMO",
        "ip     ipinfo.io",
        "atc    LiveATC.net",
        "ir     Flipper-IRDB",
        "games  Termux pkgs",
        "colors Gotham theme",
    )

    fun lines(version: String): List<String> = listOf(
        "text-terminal ${version.ifBlank { "dev" }}",
        "MIT license",
        REPO,
    ) + CREDITS
}

/**
 * A crash the app wrote down before it closed (see the app's CrashLog), read
 * back for the `crash` command. The saved text is the time on the first
 * line, the thread on the second, then the stack trace.
 */
object CrashReport {
    /** Shown on the home screen once after a crash. */
    val NOTICE = listOf("! crashed last time", "  type crash for info")

    const val NONE = "no crash logged"
    const val CLEARED = "crash log cleared"

    /**
     * A few short lines: when, the exception's simple name, its message (up
     * to two lines) and the first line of our own code it came through.
     */
    fun summary(saved: String): List<String> {
        val lines = saved.lines()
        val time = lines.getOrNull(0)?.trim().orEmpty()
        val trace = lines.drop(2)
        val head = trace.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val type = head.substringBefore(':').trim().substringAfterLast('.')
        val message = head.substringAfter(':', "").trim()
        val where = trace.map { it.trim() }
            .firstOrNull { it.startsWith("at dev.textterminal.") }
            ?.let(::frameText)
        return buildList {
            add("last crash:")
            if (time.isNotEmpty()) add("  $time")
            if (type.isNotEmpty()) add(type)
            if (message.isNotEmpty()) addAll(PromptText.wrap(message).take(2))
            where?.let { add(it) }
            add("crash clear: forget it")
        }
    }

    /** `at dev.textterminal.launcher.Foo.bar(Foo.kt:12)` -> `at Foo.kt:12`. */
    private fun frameText(frame: String): String {
        val file = frame.substringAfterLast('(', "").substringBefore(')')
        return if (file.isNotEmpty()) "at $file" else frame
    }
}
