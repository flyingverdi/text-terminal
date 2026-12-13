package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.AdsbFeed
import dev.textterminal.core.RadarFormat
import dev.textterminal.core.RadarView
import dev.textterminal.launcher.ui.RadarScreen
import dev.textterminal.launcher.ui.TerminalTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The Flight Radar side app (`radar`): aircraft around the phone from a
 * public ADS-B feed, as an ASCII map and a list. Its own screen so Back
 * returns to the prompt, and so the feed is only asked while it is visible.
 */
class RadarActivity : ComponentActivity() {
    private lateinit var source: RadarSource
    private lateinit var compass: HeadingReader
    private val now = MutableStateFlow(SystemClock.elapsedRealtime())
    private val range = MutableStateFlow(RadarFormat.DEFAULT_RANGE)
    private val prefs by lazy { getSharedPreferences("radar", Context.MODE_PRIVATE) }

    /** Set when the range changes, so the feed is asked again straight away. */
    private var askNow = true

    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = !source.hasPermission() && missing().none { p -> shouldShowRequestPermissionRationale(p) }
        source.restart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = RadarSource(applicationContext)
        compass = HeadingReader(applicationContext)
        val view = intent.getStringExtra(EXTRA_VIEW)?.let { name -> RadarView.entries.firstOrNull { it.name == name } }
        val asked = intent.getIntExtra(EXTRA_RANGE, 0)
        range.value = if (asked in 1..AdsbFeed.MAX_RADIUS_NM) asked else prefs.getInt(KEY_RANGE, RadarFormat.DEFAULT_RANGE)
        if (savedInstanceState == null && !source.hasPermission()) ask.launch(missing())

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // True north needs the local declination, so follow the place.
                launch {
                    source.input.collect { i -> i.place?.let { compass.setPlace(it.latitude, it.longitude) } }
                }
                // Redraw each second, so aircraft creep along between feed answers.
                launch {
                    while (true) {
                        now.value = SystemClock.elapsedRealtime()
                        delay(1000)
                    }
                }
                // Ask the feed every few seconds, backing off while it's unreachable.
                var wait = POLL_MS
                var lastAsk = 0L
                while (true) {
                    val due = SystemClock.elapsedRealtime() - lastAsk >= wait
                    if (source.input.value.place != null && (askNow || due)) {
                        askNow = false
                        lastAsk = SystemClock.elapsedRealtime()
                        wait = if (source.refresh(range.value)) POLL_MS else (wait * 2).coerceAtMost(MAX_BACKOFF_MS)
                    }
                    delay(250)
                }
            }
        }

        setContent {
            TerminalTheme {
                val input by source.input.collectAsStateWithLifecycle()
                val time by now.collectAsStateWithLifecycle()
                val nm by range.collectAsStateWithLifecycle()
                val facing by compass.facing.collectAsStateWithLifecycle()
                RadarScreen(
                    input,
                    nm,
                    time,
                    initialView = view,
                    facing = facing,
                    onRangeTap = ::nextRange,
                    onProblemTap = ::askAgain,
                )
            }
        }
    }

    private fun nextRange() {
        range.value = RadarFormat.nextRange(range.value)
        prefs.edit().putInt(KEY_RANGE, range.value).apply()
        askNow = true
    }

    override fun onStart() {
        super.onStart()
        source.start()
        compass.start()
        askNow = true
    }

    override fun onStop() {
        source.stop()
        compass.stop()
        super.onStop()
    }

    private fun missing(): Array<String> =
        RadarSource.PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

    private fun askAgain() {
        when {
            source.hasPermission() && source.input.value.placeProblem != null ->
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            source.hasPermission() -> source.restart()
            openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            else -> ask.launch(missing())
        }
    }

    companion object {
        private const val EXTRA_VIEW = "view"
        private const val EXTRA_RANGE = "range"
        private const val KEY_RANGE = "range"

        /** The feeds allow about one request a second; every 5 s is gentle and still smooth. */
        private const val POLL_MS = 5_000L
        private const val MAX_BACKOFF_MS = 60_000L

        fun intent(context: Context, view: RadarView?, rangeNm: Int?): Intent =
            Intent(context, RadarActivity::class.java).apply {
                view?.let { putExtra(EXTRA_VIEW, it.name) }
                rangeNm?.let { putExtra(EXTRA_RANGE, it) }
            }
    }
}
