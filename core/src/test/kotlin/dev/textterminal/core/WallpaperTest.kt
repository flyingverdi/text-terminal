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
    private val apps = listOf(
        "Bandcamp", "Calculator", "Camera", "Clock", "Contacts", "Files", "Gmail", "Maps",
        "Messages", "Phone", "Settings", "A very long app name that will not fit",
    ).sorted()

    private fun lock(labels: List<String> = apps, m: WallpaperArt.Metrics = jellyStar) =
        WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.LOCK, labels, m)

    private fun texts(pic: WallpaperArt.Picture) = pic.marks.filterIsInstance<WallpaperArt.Mark.Text>()

    @Test
    fun lockShowsTheCountAndFirstAppsWithTheLaunchersMarkers() {
        val t = texts(lock())
        assertEquals("# 12 apps", t.first().text)
        assertEquals(GothamPalette.COMMENT, t.first().rgb)
        val markers = t.filter { it.text == "> " }.dropLast(1)
        assertTrue(markers.size >= 3)
        // A, B, C... groups step through red, orange, yellow like the launcher.
        assertEquals(listOf(GothamPalette.RED, GothamPalette.ORANGE, GothamPalette.YELLOW), markers.take(3).map { it.rgb })
        assertEquals(GothamPalette.YELLOW, t.last().rgb) // the prompt
    }

    @Test
    fun lockStaysBetweenTheClockAndTheShortcuts() {
        for (h in listOf(640, 854, 2400)) {
            val m = jellyStar.copy(height = h)
            val marks = lock(m = m).marks
            val tops = marks.map { if (it is WallpaperArt.Mark.Text) it.y else (it as WallpaperArt.Mark.Rect).y }
            assertTrue(tops.min() >= h * WallpaperArt.TOP - 0.5f, "overlaps the clock at $h")
            assertTrue(tops.max() + m.lineHeight <= h * WallpaperArt.BOTTOM + 0.5f, "overlaps the shortcuts at $h")
        }
    }

    @Test
    fun longNamesAreCutToFit() {
        val long = texts(lock()).first { it.text.startsWith("A very") }
        assertTrue(long.x + long.text.length * jellyStar.charWidth <= jellyStar.width - 12 * jellyStar.dp)
        assertTrue(long.text.endsWith("…"))
    }

    @Test
    fun fewAppsStillDrawsThePrompt() {
        val t = texts(lock(listOf("Phone")))
        assertEquals(listOf("# 1 apps", "> ", "Phone", "> "), t.map { it.text })
    }

    @Test
    fun homeAndPlainAreTheLauncherBackground() {
        for (pic in listOf(
            WallpaperArt.picture(WallpaperStyle.TERMINAL, WallpaperScreen.HOME, apps, jellyStar),
            WallpaperArt.picture(WallpaperStyle.PLAIN, WallpaperScreen.LOCK, apps, jellyStar),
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
        val pic = WallpaperArt.picture(style, screen, apps, m)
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
