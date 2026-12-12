package dev.textterminal.launcher

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.AtcLinks
import dev.textterminal.core.AtcTab
import dev.textterminal.core.AtcTap
import dev.textterminal.launcher.ui.AtcScreen
import dev.textterminal.launcher.ui.TerminalTheme
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * ATC Radio (`atc`): nearby airports, their frequencies and weather. Audio is
 * handed to LiveATC.net's own player or app, since its terms do not allow a
 * third-party player. Its own screen and task, like Sky and Time.
 */
class AtcActivity : ComponentActivity() {
    private lateinit var source: AtcSource
    private val now = MutableStateFlow(Instant.now())

    /** Bumped by `atc <tab>` typed while open, so the screen starts again on that tab. */
    private var opened by mutableIntStateOf(0)
    private var initialTab = AtcTab.NEAR
    private var weatherShowing = false
    private var openSettingsNext = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        openSettingsNext = !source.hasPermission() &&
            AtcSource.PERMISSIONS.none { p -> shouldShowRequestPermissionRationale(p) }
        source.locate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = AtcSource(applicationContext)
        openFrom(intent)
        if (savedInstanceState == null && !source.hasPermission()) ask.launch(AtcSource.PERMISSIONS)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                source.refreshApps()
                source.locate()
                while (true) {
                    now.value = Instant.now()
                    if (weatherShowing) source.refreshWeather()
                    delay(30_000)
                }
            }
        }

        setContent {
            TerminalTheme {
                val input by source.input.collectAsStateWithLifecycle()
                val time by now.collectAsStateWithLifecycle()
                key(opened) {
                    AtcScreen(input, time, initialTab = initialTab, onTap = ::onTap, onTab = ::onTab)
                }
            }
        }
    }

    /** `atc egll` typed while the app is already open reuses it. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
        opened++
    }

    private fun openFrom(intent: Intent) {
        val code = intent.getStringExtra(EXTRA_AIRPORT)
        val tab = intent.getStringExtra(EXTRA_TAB)?.let { name -> AtcTab.entries.firstOrNull { it.name == name } }
        initialTab = tab ?: if (code != null) AtcTab.FREQ else AtcTab.NEAR
        lifecycleScope.launch {
            source.load(code)
            if (weatherShowing) source.refreshWeather()
        }
    }

    private fun onTab(tab: AtcTab) {
        weatherShowing = tab == AtcTab.WX
        if (weatherShowing) lifecycleScope.launch { source.refreshWeather() }
    }

    private fun onTap(tap: AtcTap) {
        when (tap) {
            is AtcTap.Select -> source.select(tap.ident)
            is AtcTap.Tune -> source.tune(tap.freq)
            AtcTap.ListenWeb -> source.input.value.selected?.let { view(AtcLinks.liveAtcSearch(it.ident)) }
            AtcTap.ListenApp -> packageManager.getLaunchIntentForPackage(AtcLinks.LIVEATC_APP)?.let { startActivity(it) }
            AtcTap.GetApp -> view(AtcLinks.liveAtcAppStore()) ||
                view("https://play.google.com/store/apps/details?id=${AtcLinks.LIVEATC_APP}")
            AtcTap.RefreshWx -> lifecycleScope.launch { source.refreshWeather(force = true) }
            AtcTap.Problem -> askAgain()
        }
    }

    private fun view(url: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    private fun askAgain() {
        val granted = AtcSource.PERMISSIONS.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        when {
            granted -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            openSettingsNext -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            else -> ask.launch(AtcSource.PERMISSIONS)
        }
    }

    companion object {
        private const val EXTRA_AIRPORT = "airport"
        private const val EXTRA_TAB = "tab"

        fun intent(context: Context, airport: String?, tab: AtcTab?): Intent =
            Intent(context, AtcActivity::class.java).apply {
                airport?.let { putExtra(EXTRA_AIRPORT, it) }
                tab?.let { putExtra(EXTRA_TAB, it.name) }
            }
    }
}
