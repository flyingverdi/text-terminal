package dev.textterminal.core

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Only the wallpaper call matters here; the rest are never used. */
private class WallpaperActions(private val allowed: Boolean) : LauncherActions {
    val set = mutableListOf<WallpaperStyle>()
    override fun setWallpaper(style: WallpaperStyle): Boolean {
        if (allowed) set += style
        return allowed
    }
    override fun launch(app: AppEntry) = Unit
    override fun uninstall(app: AppEntry) = Unit
    override fun showInfo(app: AppEntry) = Unit
    override fun openSettings() = Unit
    override fun setFlashlight(on: Boolean?): Boolean? = null
    override fun volumePercent() = 0
    override fun setVolumePercent(percent: Int) = Unit
    override fun brightnessPercent() = 0
    override fun setBrightnessPercent(percent: Int) = Outcome.DONE
    override fun setRinger(mode: RingerMode) = Outcome.DONE
    override fun ledStatus(): List<Pair<String, String>>? = null
    override fun openLedSettings() = false
    override fun startTimer(seconds: Int, label: String?) = false
    override fun showTimers() = false
    override fun nextAlarm(): java.time.LocalDateTime? = null
    override fun setAlarm(spec: AlarmSpec) = false
    override fun showAlarms() = false
    override fun dismissAlarm(target: AlarmTarget) = false
    override fun snoozeAlarm() = false
}

class WallpaperCommandTest {
    @Test
    fun parsesStyles() {
        assertEquals(Command.Wallpaper(WallpaperStyle.TERMINAL), CommandParser.parse("wallpaper"))
        assertEquals(Command.Wallpaper(WallpaperStyle.TERMINAL), CommandParser.parse("wall"))
        assertEquals(Command.Wallpaper(WallpaperStyle.PLAIN), CommandParser.parse("wallpaper Plain"))
        assertEquals(Command.Usage("usage: wallpaper [plain]"), CommandParser.parse("wallpaper pink"))
    }

    @Test
    fun setsTheWallpaper() {
        val actions = WallpaperActions(allowed = true)
        val r = CommandRunner(actions).run("wallpaper", emptyList())
        assertEquals(listOf(WallpaperStyle.TERMINAL), actions.set)
        assertEquals(listOf("> wallpaper", "wallpaper: setting lock + home"), r.lines.map { it.text })
    }

    @Test
    fun saysSoWhenThePhoneRefuses() {
        val r = CommandRunner(WallpaperActions(allowed = false)).run("wallpaper plain", emptyList())
        assertEquals(OutputLine("wallpaper: not allowed here", OutputLine.Kind.ERROR), r.lines.last())
    }
}

class WallpaperArtTest {
    /** The Jelly Star: 480x854 at density 2, 15sp text. */
    private val jellyStar = WallpaperArt.Metrics(width = 480, height = 854, lineHeight = 35f, charWidth = 18f, dp = 2f)

    @Test
    fun lockIsTheDividerAndPromptAboveTheShortcuts() {
        for (h in listOf(640, 854, 2400)) {
            val m = jellyStar.copy(height = h)
            val marks = WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.LOCK, m).marks
            val divider = marks[0] as WallpaperArt.Mark.Rect
            val prompt = marks[1] as WallpaperArt.Mark.Text
            val cursor = marks[2] as WallpaperArt.Mark.Rect
            assertEquals(GothamPalette.BLUE, divider.rgb)
            assertEquals("> ", prompt.text)
            assertEquals(GothamPalette.YELLOW, prompt.rgb)
            assertEquals(GothamPalette.YELLOW, cursor.rgb)
            assertTrue(divider.y < prompt.y)
            assertTrue(cursor.y + cursor.h <= h * WallpaperArt.BOTTOM + 0.5f, "overlaps the shortcuts at $h")
            assertEquals(m.width - 2 * 12 * m.dp, divider.w)
        }
    }

    @Test
    fun homeAndPlainAreTheLauncherBackground() {
        for (pic in listOf(
            WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.HOME, jellyStar),
            WallpaperArt.picture(WallpaperStyle.PLAIN, WallpaperScreen.LOCK, jellyStar),
        )) {
            assertTrue(pic.marks.isEmpty())
            assertEquals(GothamPalette.BACKGROUND, pic.background)
        }
    }

    /**
     * Draws the wallpapers at the Jelly Star's 480x854 into build/wallpaper-preview,
     * the same way the app does, so they can be looked at without a phone.
     */
    @Test
    fun writesPreviews() {
        val dir = File("build/wallpaper-preview").apply { mkdirs() }
        for (style in WallpaperStyle.entries) for (screen in WallpaperScreen.entries) {
            val img = render(style, screen, 480, 854)
            ImageIO.write(img, "png", File(dir, "${style.name.lowercase()}-${screen.name.lowercase()}.png"))
        }
    }

    private fun render(style: WallpaperStyle, screen: WallpaperScreen, w: Int, h: Int): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = Font(Font.MONOSPACED, Font.PLAIN, 30) // 15sp at density 2
        val fm = g.fontMetrics
        val m = WallpaperArt.Metrics(w, h, fm.height.toFloat(), fm.charWidth('M').toFloat(), 2f)
        val pic = WallpaperArt.picture(style, screen, m)
        g.color = Color(pic.background)
        g.fillRect(0, 0, w, h)
        for (mark in pic.marks) when (mark) {
            is WallpaperArt.Mark.Text -> {
                g.color = Color(mark.rgb)
                g.drawString(mark.text, mark.x, mark.y + fm.ascent)
            }
            is WallpaperArt.Mark.Rect -> {
                g.color = Color(mark.rgb)
                g.fillRect(mark.x.toInt(), mark.y.toInt(), mark.w.toInt().coerceAtLeast(1), mark.h.toInt().coerceAtLeast(1))
            }
        }
        g.dispose()
        return img
    }
}
