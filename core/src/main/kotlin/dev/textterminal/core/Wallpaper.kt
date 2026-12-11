package dev.textterminal.core

/** Which wallpaper the `wallpaper` command sets. */
enum class WallpaperStyle {
    /** Lock screen: a dim boot log under the clock. Home: background with scanlines. */
    TERMINAL,

    /** Both screens: the plain Gotham background. */
    PLAIN,
}

/** Which of Android's two wallpapers to draw. */
enum class WallpaperScreen { LOCK, HOME }

/**
 * Lays out the wallpapers on a grid of monospace character cells, so the app
 * (Android Canvas) and the preview test (java.awt) draw the same picture.
 */
object WallpaperArt {
    /** Characters across the screen; the text is small so it stays in the background. */
    const val COLUMNS = 40

    /** Text in one colour, starting at a cell. [rgb] is 0xRRGGBB. */
    data class Run(val row: Int, val col: Int, val text: String, val rgb: Int)

    data class Picture(
        val background: Int,
        /** Every this many pixels, one pixel row of [scanline] colour; 0 for none. */
        val scanlineEvery: Int,
        val scanline: Int,
        val runs: List<Run>,
    )

    /** The block cursor, drawn as a filled cell rather than a glyph so every font shows it. */
    const val CURSOR = "█"

    private const val LEFT = 2

    /**
     * [rows] is how many text rows fit the screen. The lock screen's own clock
     * sits in the top third and its shortcuts at the bottom, so the text goes
     * in between, a little below the middle.
     */
    fun picture(style: WallpaperStyle, screen: WallpaperScreen, rows: Int): Picture {
        val p = GothamPalette
        if (style == WallpaperStyle.PLAIN) return Picture(p.BACKGROUND, 0, p.BACKGROUND, emptyList())
        val runs = if (screen == WallpaperScreen.LOCK) bootLog(rows) else emptyList()
        return Picture(p.BACKGROUND, scanlineEvery = 4, scanline = p.BACKGROUND_ALT, runs = runs)
    }

    private fun bootLog(rows: Int): List<Run> {
        val p = GothamPalette
        val lines: List<List<Pair<String, Int>>> = listOf(
            listOf("text-terminal" to p.CYAN, "  tty1" to p.COMMENT),
            listOf("gotham // jelly star" to p.COMMENT),
            emptyList(),
            ok("palette loaded"),
            ok("apps indexed"),
            ok("session locked"),
            emptyList(),
            listOf("$ " to p.PURPLE, "unlock --swipe-up" to p.FOREGROUND_DIM),
            listOf(CURSOR to p.FOREGROUND_DIM),
        )
        // Start about 58% of the way down, but never run into the bottom 15%.
        val top = minOf(rows * 58 / 100, rows * 85 / 100 - lines.size).coerceAtLeast(0)
        return lines.flatMapIndexed { i, parts ->
            var col = LEFT
            parts.map { (text, rgb) -> Run(top + i, col, text, rgb).also { col += text.length } }
        }
    }

    private fun ok(text: String): List<Pair<String, Int>> {
        val p = GothamPalette
        return listOf("[ " to p.COMMENT, "ok" to p.GREEN, " ] " to p.COMMENT, text to p.FOREGROUND_DIM)
    }
}
