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
    @Test
    fun lockTextStaysBetweenTheClockAndTheShortcuts() {
        for (rows in listOf(20, 34, 60)) {
            val runs = WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.LOCK, rows).runs
            assertTrue(runs.isNotEmpty())
            assertTrue(runs.minOf { it.row } >= rows / 3, "overlaps the clock at $rows rows")
            assertTrue(runs.maxOf { it.row } < rows * 85 / 100, "overlaps the shortcuts at $rows rows")
            assertTrue(runs.all { it.col + it.text.length <= WallpaperArt.COLUMNS })
        }
    }

    @Test
    fun homeAndPlainHaveNoText() {
        assertTrue(WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.HOME, 34).runs.isEmpty())
        val plain = WallpaperArt.picture(WallpaperStyle.PLAIN, WallpaperScreen.LOCK, 34)
        assertTrue(plain.runs.isEmpty())
        assertEquals(0, plain.scanlineEvery)
        assertEquals(GothamPalette.BACKGROUND, plain.background)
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
        // Same sizing as the app: font size from the cell width, rows from the line height.
        val cellW = w.toFloat() / WallpaperArt.COLUMNS
        g.font = Font(Font.MONOSPACED, Font.PLAIN, 12).let { f ->
            f.deriveFont(12f * cellW / g.getFontMetrics(f).charWidth('M'))
        }
        val lineH = g.font.size2D * 1.25f
        val rows = (h / lineH).toInt()
        val pic = WallpaperArt.picture(style, screen, rows)
        g.color = Color(pic.background)
        g.fillRect(0, 0, w, h)
        if (pic.scanlineEvery > 0) {
            g.color = Color(pic.scanline)
            for (y in 0 until h step pic.scanlineEvery) g.fillRect(0, y, w, 1)
        }
        val ascent = g.fontMetrics.ascent
        for (run in pic.runs) {
            g.color = Color(run.rgb)
            val x = (run.col * cellW).toInt()
            val y = (run.row * lineH).toInt()
            if (run.text == WallpaperArt.CURSOR) {
                g.fillRect(x, y, cellW.toInt(), lineH.toInt() - 2)
            } else {
                g.drawString(run.text, x, y + ascent)
            }
        }
        g.dispose()
        return img
    }
}
