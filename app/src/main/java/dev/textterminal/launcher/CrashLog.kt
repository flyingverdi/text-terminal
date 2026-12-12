package dev.textterminal.launcher

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Writes down an uncaught crash before the app closes, so the next time the
 * home screen opens it can say so and `crash` can show what went wrong.
 * Every screen, the launcher's and the side apps', runs in the one process,
 * so one handler covers them all. Nothing leaves the phone.
 *
 * The file is the time, the thread, then the stack trace (see core's
 * CrashReport). A second marker file means the home screen hasn't shown
 * its notice for it yet.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    private const val UNSEEN = "last-crash.unseen"
    private const val MAX_CHARS = 16_000
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun install(context: Context) {
        val dir = context.applicationContext.filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Never let writing the log stop Android's own crash handling.
            runCatching { write(dir, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun write(dir: File, thread: Thread, error: Throwable) {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val text = "${LocalDateTime.now().format(TIME)}\n${thread.name}\n$trace".take(MAX_CHARS)
        File(dir, FILE).writeText(text)
        File(dir, UNSEEN).writeText("")
    }

    fun last(context: Context): String? = File(context.filesDir, FILE).takeIf { it.exists() }?.readText()

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
        File(context.filesDir, UNSEEN).delete()
    }

    /** True once after each new crash: the home screen shows a notice then. */
    fun takeUnseen(context: Context): Boolean = File(context.filesDir, UNSEEN).delete()
}
