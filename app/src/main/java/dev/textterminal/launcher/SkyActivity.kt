package dev.textterminal.launcher

import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.Observer
import dev.textterminal.core.SkyCalc
import dev.textterminal.core.SkyInput
import dev.textterminal.core.SkyReport
import dev.textterminal.core.SkySection
import dev.textterminal.core.Tle
import dev.textterminal.launcher.ui.SkyScreen
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Sky and Time side app (`sky`): Sun, Moon, ISS passes and clock
 * accuracy. Its own screen so Back returns to the prompt and so GPS only runs
 * while it is visible: it starts in [onStart] and stops in [onStop].
 */
class SkyActivity : ComponentActivity() {
    private lateinit var source: SkySource
    private val now = MutableStateFlow(ZonedDateTime.now())
    private val report = MutableStateFlow<SkyReport?>(null)

    /** What the last [report] was worked out for, so it is redone only when that changes. */
    private var reportKey: Triple<Long, Pair<Int, Int>?, Tle?>? = null

    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = missing().isNotEmpty() && missing().none { p -> shouldShowRequestPermissionRationale(p) }
        source.restart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = SkySource(applicationContext)
        val section = intent.getStringExtra(EXTRA_SECTION)?.let { name -> SkySection.entries.firstOrNull { it.name == name } }
        if (savedInstanceState == null && missing().isNotEmpty()) ask.launch(missing())

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { source.refreshTle() }
                while (true) {
                    source.tick()
                    val time = ZonedDateTime.now()
                    now.value = time
                    recompute(source.input.value, time.toInstant(), time.zone)
                    delay(1000 - System.currentTimeMillis() % 1000)
                }
            }
        }

        setContent {
            TerminalTheme {
                val input by source.input.collectAsStateWithLifecycle()
                val time by now.collectAsStateWithLifecycle()
                val sky by report.collectAsStateWithLifecycle()
                SkyScreen(input, sky, time, initialSection = section, onProblemTap = ::askAgain)
            }
        }
    }

    /** Works the sky out again each minute, or when the place (to about 1 km) or orbit data changes. */
    private suspend fun recompute(input: SkyInput, at: Instant, zone: ZoneId) {
        val key = Triple(at.epochSecond / 60, input.location?.observer?.let(::roughly), input.tle)
        if (key == reportKey) return
        reportKey = key
        report.value = withContext(Dispatchers.Default) { SkyCalc.report(input, at, zone) }
    }

    private fun roughly(o: Observer) = (o.latitude * 100).roundToInt() to (o.longitude * 100).roundToInt()

    override fun onStart() {
        super.onStart()
        source.start()
    }

    override fun onStop() {
        source.stop()
        super.onStop()
    }

    private fun missing(): Array<String> =
        SkySource.PERMISSIONS.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            .toTypedArray()

    private fun askAgain() {
        val gpsOff = !getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER)
        when {
            missing().isEmpty() && gpsOff -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            missing().isEmpty() -> source.restart()
            openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            else -> ask.launch(missing())
        }
    }

    companion object {
        private const val EXTRA_SECTION = "section"

        fun intent(context: Context, section: SkySection?): Intent =
            Intent(context, SkyActivity::class.java).apply { section?.let { putExtra(EXTRA_SECTION, it.name) } }
    }
}
