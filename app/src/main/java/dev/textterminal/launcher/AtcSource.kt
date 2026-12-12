package dev.textterminal.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import dev.textterminal.core.Airport
import dev.textterminal.core.AirportDb
import dev.textterminal.core.AtcFormat
import dev.textterminal.core.AtcInput
import dev.textterminal.core.AtcLinks
import dev.textterminal.core.AtcWeather
import dev.textterminal.core.Freq
import dev.textterminal.core.Metar
import dev.textterminal.core.Observer
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What ATC Radio needs from the phone: the bundled airport list, a rough
 * location (the last fix, or one network fix; no GPS), the picked airport
 * (kept between visits) and its METAR/TAF from aviationweather.gov.
 */
class AtcSource(private val context: Context) {
    private val locations = context.getSystemService(LocationManager::class.java)
    private val prefs = context.getSharedPreferences("atc", Context.MODE_PRIVATE)
    private val _input = MutableStateFlow(AtcInput())
    val input: StateFlow<AtcInput> = _input.asStateFlow()
    private val fetching = Mutex()

    fun hasPermission(): Boolean = PERMISSIONS.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    /** Loads the airport list (once per process) and picks [code], else the airport picked last time. */
    suspend fun load(code: String?) {
        val airports = withContext(Dispatchers.IO) { airports(context) }
        val wanted = code ?: prefs.getString(KEY_SELECTED, null)
        val found = wanted?.let { AirportDb.find(airports, it) }
        _input.update {
            it.copy(
                airports = airports,
                selected = found ?: it.selected,
                notFound = if (code != null && found == null) code else null,
                liveAtcAppInstalled = liveAtcInstalled(),
            )
        }
        found?.let { prefs.edit().putString(KEY_SELECTED, it.ident).apply() }
    }

    fun select(ident: String) {
        val airport = _input.value.airports?.let { AirportDb.find(it, ident) } ?: return
        prefs.edit().putString(KEY_SELECTED, airport.ident).apply()
        _input.update { it.copy(selected = airport, tuned = null, notFound = null) }
    }

    fun tune(freq: Freq) = _input.update { it.copy(tuned = freq) }

    /** Rechecked on each start, since the LiveATC app can be installed while this is open. */
    fun refreshApps() = _input.update { it.copy(liveAtcAppInstalled = liveAtcInstalled()) }

    private fun liveAtcInstalled() = context.packageManager.getLaunchIntentForPackage(AtcLinks.LIVEATC_APP) != null

    @SuppressLint("MissingPermission") // checked by hasPermission()
    fun locate() {
        if (!hasPermission()) {
            _input.update { it.copy(locationProblem = "allow location (tap)") }
            return
        }
        _input.update { it.copy(locationProblem = null) }
        lastKnown()?.let(::onLocation)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { locations.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider == null) {
            if (_input.value.location == null) _input.update { it.copy(locationProblem = "location is off (tap)") }
            return
        }
        runCatching {
            locations.getCurrentLocation(provider, null, context.mainExecutor) { loc -> loc?.let(::onLocation) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? =
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { locations.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }

    private fun onLocation(loc: Location) {
        _input.update { it.copy(location = Observer(loc.latitude, loc.longitude), locationProblem = null) }
    }

    /**
     * Fetches the picked airport's METAR and TAF, unless the ones held are
     * newer than [WX_MAX_AGE_MS] (or [force]).
     */
    suspend fun refreshWeather(force: Boolean = false) = fetching.withLock {
        val airport = _input.value.selected ?: return@withLock
        val held = _input.value.weather?.takeIf { it.ident == airport.ident }
        val fresh = held?.fetchedAt?.let { System.currentTimeMillis() - it.toEpochMilli() < WX_MAX_AGE_MS } == true
        if (!force && fresh && held?.problem == null) return@withLock
        _input.update { it.copy(weather = (held ?: AtcWeather(airport.ident)).copy(loading = true)) }
        val fetched = withContext(Dispatchers.IO) { fetchWeather(airport) }
        val result = fetched ?: (held ?: AtcWeather(airport.ident)).copy(loading = false, problem = "wx: offline (tap)")
        // Only keep it if the same airport is still picked.
        _input.update { if (it.selected?.ident == airport.ident) it.copy(weather = result) else it }
    }

    /** The airport's weather, or null when aviationweather.gov could not be reached. */
    private fun fetchWeather(airport: Airport): AtcWeather? {
        val id = URLEncoder.encode(airport.ident, "UTF-8")
        val metarText = try {
            download("$API/metar?ids=$id&format=raw")
        } catch (e: IOException) {
            return null
        }
        val tafText = try {
            download("$API/taf?ids=$id&format=raw")
        } catch (e: IOException) {
            ""
        }
        val metar = metarText.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.let(Metar::parse)
        val taf = tafText.trim().takeIf { it.isNotEmpty() }?.let(AtcFormat::splitTaf).orEmpty()
        return AtcWeather(
            airport.ident,
            metar = metar,
            taf = taf,
            fetchedAt = Instant.now(),
            problem = if (metar == null) "no metar for ${airport.ident}" else null,
        )
    }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        // aviationweather.gov asks clients for their own user agent.
        connection.setRequestProperty("User-Agent", "text-terminal-launcher/1.0 (atc)")
        try {
            return when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                204 -> ""
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

        /** NOAA's Aviation Weather Center data API: free, no key, 100 requests a minute. */
        private const val API = "https://aviationweather.gov/api/data"

        /** METARs come out hourly (more often in bad weather). */
        const val WX_MAX_AGE_MS = 5 * 60 * 1000L
        private const val KEY_SELECTED = "selected"

        @Volatile private var cache: List<Airport>? = null

        /** About 10,000 airports from assets/airports.tsv; parsed once per process. */
        fun airports(context: Context): List<Airport> = cache ?: synchronized(this) {
            cache ?: context.assets.open("airports.tsv").bufferedReader().useLines { AirportDb.parse(it) }.also { cache = it }
        }
    }
}
