package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssMeasurementsEvent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import dev.textterminal.core.ClockReading
import dev.textterminal.core.Observer
import dev.textterminal.core.SkyInput
import dev.textterminal.core.SkyLocation
import dev.textterminal.core.Tle
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.DateTimeException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * What the Sky and Time screen needs from the phone: where it is (GPS, or the
 * last network fix until GPS answers), GPS time from the GNSS chip, Android's
 * network time, and the ISS's orbital elements from CelesTrak, kept for a
 * few hours. GPS runs only between [start] and [stop].
 */
class SkySource(private val context: Context) {
    private val locations = context.getSystemService(LocationManager::class.java)
    private val prefs = context.getSharedPreferences("sky", Context.MODE_PRIVATE)
    private val _input = MutableStateFlow(SkyInput())
    val input: StateFlow<SkyInput> = _input.asStateFlow()

    /** Last GPS time reading: phone minus GPS in ms, when it was taken, and whether from the chip's clock. */
    private var gpsOffset: Triple<Double, Long, Boolean>? = null
    private var leapSeconds = ClockReading.GPS_LEAP_SECONDS
    private var running = false

    private val listener = LocationListener { onLocation(it) }

    private val measurements = object : GnssMeasurementsEvent.Callback() {
        override fun onGnssMeasurementsReceived(event: GnssMeasurementsEvent) = onClock(event)
    }

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    init {
        prefs.getString(KEY_TLE, null)?.let { Tle.parse(it) }?.let { tle -> _input.update { it.copy(tle = tle) } }
    }

    @SuppressLint("MissingPermission") // checked by hasPermission()
    fun start() {
        if (running) return
        if (!hasPermission()) {
            _input.update { it.copy(locationProblem = "allow location (tap)", gpsProblem = "allow location (tap)") }
            return
        }
        running = true
        _input.update { it.copy(locationProblem = null, gpsProblem = null) }
        lastKnown()?.let(::onLocation)
        if (!locations.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            _input.update { it.copy(gpsProblem = "gps is off (tap)", locationProblem = it.location?.let { null } ?: "location is off") }
            return
        }
        runCatching {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        }
        runCatching { locations.registerGnssMeasurementsCallback(context.mainExecutor, measurements) }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { locations.removeUpdates(listener) }
        runCatching { locations.unregisterGnssMeasurementsCallback(measurements) }
    }

    fun restart() {
        stop()
        start()
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? =
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { locations.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }

    private fun onLocation(loc: Location) {
        val gps = loc.provider == LocationManager.GPS_PROVIDER
        val fresh = SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos < 10_000_000_000L
        if (gps && fresh && gpsOffset?.third != true) {
            // A fix's timestamp is GPS time rounded by the chip: good to about a second.
            gpsOffset = Triple(systemMsAt(loc.elapsedRealtimeNanos) - loc.time, loc.elapsedRealtimeNanos, false)
        }
        val place = SkyLocation(
            Observer(loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else 0.0),
            accuracyMeters = if (loc.hasAccuracy()) loc.accuracy.toDouble() else null,
            fromGps = gps && fresh,
        )
        _input.update { it.copy(location = place, locationProblem = null) }
    }

    /** GPS time from the chip's own clock, which is good to well under a millisecond. */
    private fun onClock(event: GnssMeasurementsEvent) {
        val c = event.clock
        if (!c.hasFullBiasNanos()) return
        val gpsNanos = (c.timeNanos - c.fullBiasNanos).toDouble() - (if (c.hasBiasNanos()) c.biasNanos else 0.0)
        if (c.hasLeapSecond()) leapSeconds = c.leapSecond
        val utcMs = gpsNanos / 1e6 + GPS_EPOCH_MS - leapSeconds * 1000L
        val at = if (c.hasElapsedRealtimeNanos()) c.elapsedRealtimeNanos else SystemClock.elapsedRealtimeNanos()
        val offset = systemMsAt(at) - utcMs
        if (abs(offset) < 86_400_000) gpsOffset = Triple(offset, at, true)
    }

    /** What the phone's wall clock read at an elapsed-realtime moment. */
    private fun systemMsAt(elapsedNanos: Long): Double =
        System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - elapsedNanos) / 1e6

    /** Refreshes the clock readings; called every second while the screen shows. */
    fun tick() {
        val network = try {
            System.currentTimeMillis() - SystemClock.currentNetworkTimeClock().millis().toDouble()
        } catch (e: DateTimeException) {
            null
        }
        val gps = gpsOffset
        val reading = ClockReading(
            vsGpsMs = gps?.first,
            fromGnssClock = gps?.third ?: false,
            gpsAgeSeconds = gps?.let { (SystemClock.elapsedRealtimeNanos() - it.second) / 1_000_000_000L } ?: 0,
            vsNetworkMs = network,
            leapSeconds = leapSeconds,
        )
        _input.update { it.copy(clock = reading, gpsProblem = if (gps != null) null else it.gpsProblem) }
    }

    /** Fetches fresh ISS elements unless the saved ones are recent. */
    suspend fun refreshTle() {
        val fetched = prefs.getLong(KEY_FETCHED, 0)
        if (_input.value.tle != null && System.currentTimeMillis() - fetched < TLE_MAX_AGE_MS) return
        val text = withContext(Dispatchers.IO) {
            try {
                download(TLE_URL)
            } catch (e: IOException) {
                null
            }
        }
        val tle = text?.let { Tle.parse(it) }
        if (tle == null) {
            _input.update { it.copy(tleProblem = if (it.tle == null) "iss: offline" else "iss: offline, saved data") }
            return
        }
        prefs.edit().putString(KEY_TLE, text).putLong(KEY_FETCHED, System.currentTimeMillis()).apply()
        _input.update { it.copy(tle = tle, tleProblem = null) }
    }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        /** CelesTrak's current elements for the ISS (NORAD 25544). No key needed. */
        private const val TLE_URL = "https://celestrak.org/NORAD/elements/gp.php?CATNR=25544&FORMAT=TLE"

        /** CelesTrak updates a few times a day and asks clients not to poll more often. */
        private const val TLE_MAX_AGE_MS = 6 * 60 * 60 * 1000L
        private const val KEY_TLE = "tle"
        private const val KEY_FETCHED = "tle_fetched"

        /** 1980-01-06T00:00:00Z, the start of GPS time. */
        private const val GPS_EPOCH_MS = 315_964_800_000L
    }
}
