package dev.textterminal.core

/** Which wallpaper the `wallpaper` command sets. */
enum class WallpaperStyle {
    /** Lock screen: the launcher divider and prompt. Home: the launcher background. */
    TERMINAL,

    /** Both screens: the launcher background only. */
    PLAIN,
}

/** Which of Android's two wallpapers to draw. */
enum class WallpaperScreen { LOCK, HOME }

/**
 * Lays the wallpapers out in pixels, so the app (Android Canvas) and the
 * preview test (java.awt) draw the same picture. The lock screen has only the
 * launcher's divider and its yellow prompt with the block cursor, at the
 * launcher's own size, on the launcher background.
 */
object WallpaperArt {
    /** Sizes in pixels, taken from the launcher's own text so the wallpaper matches the home screen. */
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

    /**
     * Where the prompt ends, as a share of the height: above the lock
     * screen's shortcuts and fingerprint icon at the bottom.
     */
    const val BOTTOM = 0.82f

    fun picture(style: WallpaperStyle, screen: WallpaperScreen, m: Metrics): Picture {
        val p = GothamPalette
        if (style == WallpaperStyle.PLAIN || screen == WallpaperScreen.HOME) return Picture(p.BACKGROUND, emptyList())

        // The launcher's spacing: 12dp side padding, a 1dp divider, 6dp above the prompt.
        val left = 12 * m.dp
        val promptTop = m.height * BOTTOM - m.lineHeight
        val dividerTop = promptTop - 6 * m.dp - 1 * m.dp
        return Picture(
            p.BACKGROUND,
            listOf(
                Mark.Rect(left, dividerTop, m.width - 2 * left, 1 * m.dp, p.BLUE),
                Mark.Text(left, promptTop, "> ", p.YELLOW),
                Mark.Rect(left + 2 * m.charWidth, promptTop, m.charWidth, m.lineHeight, p.YELLOW),
            ),
        )
    }
}
