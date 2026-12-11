package dev.textterminal.core

/** Which wallpaper the `wallpaper` command sets. */
enum class WallpaperStyle {
    /** Lock screen: a snapshot of the home screen's app list and prompt. Home: the launcher background. */
    TERMINAL,

    /** Both screens: the launcher background only. */
    PLAIN,
}

/** Which of Android's two wallpapers to draw. */
enum class WallpaperScreen { LOCK, HOME }

/**
 * Lays the wallpapers out in pixels, so the app (Android Canvas) and the
 * preview test (java.awt) draw the same picture. The lock screen copies the
 * launcher as it is now: the app count, the first apps with their coloured
 * `>` markers, the divider and the yellow prompt with its block cursor.
 */
object WallpaperArt {
    /**
     * Sizes in pixels, taken from the launcher's own text and spacing so the
     * wallpaper lines up with the home screen.
     */
    data class Metrics(
        val width: Int,
        val height: Int,
        /** Height of one line of the launcher's 15sp monospace text. */
        val lineHeight: Float,
        /** Width of one character. */
        val charWidth: Float,
        /** One density-independent pixel. */
        val dp: Float,
    )

    sealed interface Mark {
        /** Text whose top-left corner is at [x], [y]. [rgb] is 0xRRGGBB. */
        data class Text(val x: Float, val y: Float, val text: String, val rgb: Int) : Mark
        data class Rect(val x: Float, val y: Float, val w: Float, val h: Float, val rgb: Int) : Mark
    }

    data class Picture(val background: Int, val marks: List<Mark>)

    /** The `>` marker colours, in the same order as the launcher's app list. */
    val ROW_ACCENTS = GothamPalette.run { listOf(RED, ORANGE, YELLOW, GREEN, CYAN, PURPLE) }

    /**
     * The lock screen's clock fills the top third and its shortcuts the
     * bottom corners, so the snapshot goes in between.
     */
    const val TOP = 0.36f
    const val BOTTOM = 0.82f

    /** [apps] are the app labels in the launcher's order. */
    fun picture(style: WallpaperStyle, screen: WallpaperScreen, apps: List<String>, m: Metrics): Picture {
        val p = GothamPalette
        if (style == WallpaperStyle.PLAIN || screen == WallpaperScreen.HOME) return Picture(p.BACKGROUND, emptyList())

        // The launcher's spacing: 12dp side padding, 6dp above and below each
        // app row, 6dp under the count, a 1dp divider and 6dp above the prompt.
        val left = 12 * m.dp
        val rowPitch = m.lineHeight + 12 * m.dp
        val promptBlock = 1 * m.dp + 6 * m.dp + m.lineHeight
        val top = m.height * TOP
        val bottom = m.height * BOTTOM
        val roomForRows = bottom - top - m.lineHeight - 6 * m.dp - promptBlock
        val shown = (roomForRows / rowPitch).toInt().coerceIn(0, apps.size)
        val maxChars = ((m.width - 2 * left) / m.charWidth).toInt() - 2

        val marks = mutableListOf<Mark>()
        var y = top
        marks += Mark.Text(left, y, "# ${apps.size} apps", p.COMMENT)
        y += m.lineHeight + 6 * m.dp

        val slots = LetterAccent.groupSlots(apps, ROW_ACCENTS.size)
        for (i in 0 until shown) {
            val ty = y + 6 * m.dp
            marks += Mark.Text(left, ty, "> ", ROW_ACCENTS[slots[i]])
            marks += Mark.Text(left + 2 * m.charWidth, ty, clip(apps[i], maxChars), p.FOREGROUND)
            y += rowPitch
        }
        // The list continues below; the launcher shows it cut off by the divider too.
        y = maxOf(y, bottom - promptBlock)

        marks += Mark.Rect(left, y, m.width - 2 * left, 1 * m.dp, p.BLUE)
        y += 1 * m.dp + 6 * m.dp
        marks += Mark.Text(left, y, "> ", p.YELLOW)
        marks += Mark.Rect(left + 2 * m.charWidth, y, m.charWidth, m.lineHeight, p.YELLOW)
        return Picture(p.BACKGROUND, marks)
    }

    private fun clip(label: String, max: Int) = if (label.length <= max) label else label.take(maxOf(0, max - 1)) + "…"
}
