package dev.textterminal.launcher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import dev.textterminal.core.WallpaperArt
import dev.textterminal.core.WallpaperScreen
import dev.textterminal.core.WallpaperStyle
import kotlin.concurrent.thread

/**
 * Draws [WallpaperArt] at the screen's size and sets it as the lock and home
 * wallpapers. Needs SET_WALLPAPER, which Android grants at install.
 */
class WallpaperPainter(context: Context) {
    private val manager = WallpaperManager.getInstance(context)
    private val metrics = context.resources.displayMetrics

    /** False if this phone does not let apps set wallpapers. Drawing and setting run off the main thread. */
    fun set(style: WallpaperStyle): Boolean {
        if (!manager.isWallpaperSupported || !manager.isSetWallpaperAllowed) return false
        thread(name = "wallpaper") {
            try {
                val w = metrics.widthPixels
                val h = metrics.heightPixels
                for (screen in WallpaperScreen.entries) {
                    val flag = if (screen == WallpaperScreen.LOCK) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
                    val bitmap = draw(style, screen, w, h)
                    manager.setBitmap(bitmap, null, true, flag)
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                Log.w("WallpaperPainter", "could not set wallpaper", e)
            }
        }
        return true
    }

    /** Same sizing as the preview test in core: font from the cell width, rows from the line height. */
    private fun draw(style: WallpaperStyle, screen: WallpaperScreen, w: Int, h: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 12f }
        val cellW = w.toFloat() / WallpaperArt.COLUMNS
        paint.textSize = 12f * cellW / paint.measureText("M")
        val lineH = paint.textSize * 1.25f
        val pic = WallpaperArt.picture(style, screen, (h / lineH).toInt())

        canvas.drawColor(opaque(pic.background))
        if (pic.scanlineEvery > 0) {
            paint.color = opaque(pic.scanline)
            for (y in 0 until h step pic.scanlineEvery) canvas.drawRect(0f, y.toFloat(), w.toFloat(), y + 1f, paint)
        }
        val ascent = -paint.fontMetrics.ascent
        for (run in pic.runs) {
            paint.color = opaque(run.rgb)
            val x = run.col * cellW
            val y = run.row * lineH
            if (run.text == WallpaperArt.CURSOR) {
                canvas.drawRect(x, y, x + cellW, y + lineH - 2, paint)
            } else {
                canvas.drawText(run.text, x, y + ascent, paint)
            }
        }
        return bitmap
    }

    private fun opaque(rgb: Int) = rgb or 0xFF000000.toInt()
}
