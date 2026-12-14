package dev.textterminal.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import dev.textterminal.core.AqiScale
import dev.textterminal.core.OpenMeteo
import dev.textterminal.core.Units
import dev.textterminal.core.Weather
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where weather comes from. Swapped for a fake in tests. */
interface WeatherSource {
    fun hasLocationPermission(): Boolean

    /** The last weather fetched, kept across restarts, or null. */
    fun cached(): Weather?

    /** Fetches fresh weather. Throws [WeatherException] with a short message on failure. */
    suspend fun fetch(): Weather
}

class WeatherException(message: String) : Exception(message)

/**
 * Open-Meteo (no API key; forecast plus air quality) for the phone's approximate location. Location comes
 * from the network provider (cell and Wi-Fi), which is far cheaper than GPS,
 * and a recent fix is reused instead of asking for a new one.
 */
class OpenMeteoWeatherSource(private val context: Context) : WeatherSource {
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private val locations = context.getSystemService(LocationManager::class.java)
    private val units = Units.forCountry(Locale.getDefault().country)

    override fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun cached(): Weather? {
        val json = prefs.getString("json", null) ?: return null
        val updated = prefs.getString("updated", null)?.let(LocalDateTime::parse) ?: return null
        val savedUnits = prefs.getString("units", null)?.let { Units.valueOf(it) } ?: return null
        return runCatching { OpenMeteo.parse(json, savedUnits, updated, prefs.getString("air", null)) }.getOrNull()
    }

    override suspend fun fetch(): Weather {
        if (!hasLocationPermission()) throw WeatherException(LauncherViewModel.NEEDS_LOCATION)
        val place = location() ?: throw WeatherException("weather: no location yet")
        val json = withContext(Dispatchers.IO) {
            try {
                download(OpenMeteo.url(place.latitude, place.longitude, units))
            } catch (e: java.io.IOException) {
                throw WeatherException("weather: offline")
            }
        }
        // The AQI is a second, separate request. If it fails the weather still
        // shows, just without the AQI.
        val air = withContext(Dispatchers.IO) {
            runCatching { download(OpenMeteo.airQualityUrl(place.latitude, place.longitude, AqiScale.forUnits(units))) }.getOrNull()
        }
        val now = LocalDateTime.now()
        val weather = try {
            OpenMeteo.parse(json, units, now, air)
        } catch (e: Exception) {
            throw WeatherException("weather: bad reply")
        }
        prefs.edit()
            .putString("json", json)
            .putString("air", air)
            .putString("updated", now.toString())
            .putString("units", units.name)
            .apply()
        return weather
    }

    @Suppress("MissingPermission") // checked in fetch()
    private suspend fun location(): Location? {
        val recent = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { locations.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
        val ageMs = recent?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 }
        if (recent != null && ageMs != null && ageMs < MAX_LOCATION_AGE_MS) return recent
        if (!locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return recent
        val fresh = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                locations.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, context.mainExecutor) { cont.resume(it) }
            }
        }
        return fresh ?: recent
    }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        /** A town-level fix this recent is good enough for weather. */
        const val MAX_LOCATION_AGE_MS = 2 * 60 * 60 * 1000L
    }
}
