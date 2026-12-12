package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import dev.textterminal.core.AdsbFeed
import dev.textterminal.core.RadarInput
import dev.textterminal.core.RadarPlace
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * What Flight Radar needs from the phone: roughly where it is (network or
 * fused location, which is plenty for a radar miles wide, so GPS isn't
 * woken), and the aircraft around that spot from a public ADS-B feed.
 * Location is only listened to between [start] and [stop].
 */
class RadarSource(private val context: Context) {
    private val locations = context.getSystemService(LocationManager::class.java)
    private val _input = MutableStateFlow(RadarInput())
    val input: StateFlow<RadarInput> = _input.asStateFlow()

    private var running = false

    /** The feed that answered last, tried first next time. */
    private var preferred = 0

    private val listener = LocationListener { onLocation(it) }

    fun hasPermission(): Boolean = PERMISSIONS.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // checked by hasPermission()
    fun start() {
        if (running) return
        if (!hasPermission()) {
            _input.update { it.copy(placeProblem = "allow location (tap)") }
            return
        }
        running = true
        _input.update { it.copy(placeProblem = null) }
        lastKnown()?.let(::onLocation)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { locations.hasProvider(it) && locations.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider == null) {
            if (_input.value.place == null) _input.update { it.copy(placeProblem = "location is off (tap)") }
            return
        }
        runCatching {
            locations.requestLocationUpdates(provider, 30_000L, 200f, listener, Looper.getMainLooper())
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { locations.removeUpdates(listener) }
    }

    fun restart() {
        stop()
        start()
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { locations.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }

    private fun onLocation(loc: Location) {
        val place = RadarPlace(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else null)
        _input.update { it.copy(place = place, placeProblem = null) }
    }

    /**
     * Asks the feeds for aircraft within [rangeNm] of the phone, trying the
     * other feed if one fails. True if one answered. Keeps the last good
     * answer on screen when both fail.
     */
    suspend fun refresh(rangeNm: Int): Boolean {
        val place = _input.value.place ?: return false
        val sources = AdsbFeed.SOURCES.indices.map { (it + preferred) % AdsbFeed.SOURCES.size }
        for (i in sources) {
            val source = AdsbFeed.SOURCES[i]
            val aircraft = withContext(Dispatchers.IO) {
                try {
                    AdsbFeed.parse(download(AdsbFeed.url(source, place.latitude, place.longitude, rangeNm)))
                } catch (e: IOException) {
                    null
                } catch (e: IllegalArgumentException) {
                    null
                }
            } ?: continue
            preferred = i
            _input.update {
                it.copy(aircraft = aircraft, fetchedAtMs = SystemClock.elapsedRealtime(), source = source.name, feedProblem = null)
            }
            return true
        }
        _input.update { it.copy(feedProblem = "feed: offline") }
        return false
    }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("User-Agent", "text-terminal-launcher")
        connection.setRequestProperty("Accept", "application/json")
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Either is enough: approximate location still puts you within a couple of miles. */
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
