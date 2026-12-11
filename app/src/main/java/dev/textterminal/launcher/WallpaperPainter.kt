package dev.textterminal.launcher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import android.util.TypedValue
import dev.textterminal.core.WallpaperArt
import dev.textterminal.core.WallpaperScreen
import dev.textterminal.core.WallpaperStyle
import kotlin.concurrent.thread

/**
 * Draws [WallpaperArt] at the screen's size, with the launcher's text size, and sets it as the lock and home
 * wallpapers. Needs SET_WALLPAPER, which Android grants at install.
 */
class WallpaperPainter(context: Context) {
    private val manager = WallpaperManager.getInstance(context)
    private val metrics = context.resources.displayMetrics

    /**
     * [apps] gives the app labels in the launcher's order; it is read on the
     * background thread. False if this phone does not let apps set wallpapers.
     */
    fun set(style: WallpaperStyle, apps: () -> List<String>): Boolean {
        if (!manager.isWallpaperSupported || !manager.isSetWallpaperAllowed) return false
        thread(name = "wallpaper") {
            try {
                val labels = if (style == WallpaperStyle.PLAIN) emptyList() else apps()
                for (screen in WallpaperScreen.entries) {
                    val flag = if (screen == WallpaperScreen.LOCK) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
                    val bitmap = draw(style, screen, labels)
                    manager.setBitmap(bitmap, null, true, flag)
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                Log.w("WallpaperPainter", "could not set wallpaper", e)
            }
        }
        return true
    }

    /** Uses the launcher's own text: 15sp monospace, like TerminalText. */
    private fun draw(style: WallpaperStyle, screen: WallpaperScreen, apps: List<String>): Bitmap {
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, metrics)
        }
        val m = WallpaperArt.Metrics(w, h, paint.fontSpacing, paint.measureText("M"), metrics.density)
        val pic = WallpaperArt.picture(style, screen, apps, m)

        canvas.drawColor(opaque(pic.background))
        val ascent = -paint.fontMetrics.ascent
        for (mark in pic.marks) when (mark) {
            is WallpaperArt.Mark.Text -> {
                paint.color = opaque(mark.rgb)
                canvas.drawText(mark.text, mark.x, mark.y + ascent, paint)
            }
            is WallpaperArt.Mark.Rect -> {
                paint.color = opaque(mark.rgb)
                canvas.drawRect(mark.x, mark.y, mark.x + mark.w, mark.y + mark.h, paint)
            }
        }
        return bitmap
    }

    private fun opaque(rgb: Int) = rgb or 0xFF000000.toInt()
}
