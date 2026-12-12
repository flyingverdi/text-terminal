package dev.textterminal.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import dev.textterminal.core.LogStatus
import dev.textterminal.core.SignalLog
import java.io.Writer
import java.util.concurrent.Executors

/**
 * Records a walk or drive: a CSV row every [ROW_MS] with the GPS position and
 * what every radio hears, into Download/ (where a file manager or a PC over
 * USB finds it). A foreground service, so it keeps going with the screen off
 * and the phone in a pocket; its notification stops it.
 */
class SignalLogService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var scanner: SignalScanner
    private var writer: Writer? = null
    private var uri: Uri? = null
    private var file: String? = null
    private var rows = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scanner = SignalScanner.get(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> finish(null)
            else -> if (writer == null) begin()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        val name = SignalLog.fileName(System.currentTimeMillis())
        try {
            startForeground(NOTIFICATION_ID, notification(name, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: RuntimeException) {
            // No location permission, or Android refused a background start.
            scanner.setLog(LogStatus(error = "allow location first"))
            stopSelf()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val created = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("no file")
            val out = contentResolver.openOutputStream(created) ?: error("no file")
            uri = created
            writer = out.bufferedWriter().also { it.write(SignalLog.HEADER + "\n") }
        } catch (e: Exception) {
            fail("couldn't create the file")
            return
        }
        file = name
        rows = 0
        scanner.acquire(SCANNER_USER)
        scanner.setLog(LogStatus(recording = true, file = name))
        main.postDelayed(tick, ROW_MS)
    }

    private val tick = object : Runnable {
        override fun run() {
            val w = writer ?: return
            val row = SignalLog.row(scanner.snapshot.value, System.currentTimeMillis())
            rows++
            val n = rows
            io.execute {
                try {
                    w.write(row + "\n")
                    w.flush() // so a crash or a dead battery loses at most one row
                } catch (e: Exception) {
                    main.post { fail("couldn't write the file") }
                }
            }
            scanner.setLog(LogStatus(recording = true, file = file, rows = n))
            if (n % 12 == 0) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(file.orEmpty(), n))
            main.postDelayed(this, ROW_MS)
        }
    }

    private fun fail(why: String) = finish(why)

    /** Closes the file, publishes it to Download, and stops. */
    private fun finish(error: String?) {
        main.removeCallbacks(tick)
        val w = writer
        val u = uri
        writer = null
        uri = null
        if (w != null) scanner.release(SCANNER_USER)
        val status = LogStatus(recording = false, file = file.takeIf { error == null && w != null }, rows = rows, error = error)
        scanner.setLog(status)
        io.execute {
            runCatching { w?.close() }
            if (u != null) {
                runCatching { contentResolver.update(u, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (writer != null) finish(null)
        io.shutdown()
        super.onDestroy()
    }

    private fun notification(name: String, rows: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.signal_log_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, SignalActivity.intent(this, null), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.signal_log_title))
            .setContentText("$name · $rows rows")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.signal_log_stop), stop).build())
            .build()
    }

    companion object {
        const val ROW_MS = 5_000L
        private const val SCANNER_USER = "log"
        private const val CHANNEL = "signal_log"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"

        fun startIntent(context: Context) = Intent(context, SignalLogService::class.java).setAction(ACTION_START)
        fun stopIntent(context: Context) = Intent(context, SignalLogService::class.java).setAction(ACTION_STOP)
    }
}
