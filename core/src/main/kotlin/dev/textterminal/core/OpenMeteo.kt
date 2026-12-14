package dev.textterminal.core

import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Open-Meteo's free forecast API. It needs no API key or account
 * (https://open-meteo.com, free for non-commercial use).
 */
object OpenMeteo {
    fun url(latitude: Double, longitude: Double, units: Units): String =
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${"%.2f".format(Locale.US, latitude)}&longitude=${"%.2f".format(Locale.US, longitude)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,uv_index,weather_code,is_day,wind_speed_10m,wind_direction_10m" +
            "&daily=precipitation_probability_max,precipitation_sum,rain_sum,showers_sum,snowfall_sum" +
            "&forecast_days=1&timezone=auto" + units.query

    /**
     * Open-Meteo's air quality API, a separate host, for the index on [scale]
     * (https://open-meteo.com/en/docs/air-quality-api).
     */
    fun airQualityUrl(latitude: Double, longitude: Double, scale: AqiScale): String =
        "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=${"%.2f".format(Locale.US, latitude)}&longitude=${"%.2f".format(Locale.US, longitude)}" +
            "&current=${scale.field}&timezone=auto"

    /** The index from the air quality reply, or null if it has none. Never throws. */
    fun parseAqi(json: String?, scale: AqiScale): Int? = runCatching {
        val current = JSONObject(json ?: return null).getJSONObject("current")
        if (current.isNull(scale.field)) null else current.getDouble(scale.field).takeUnless { it.isNaN() }?.roundToInt()
    }.getOrNull()

    /**
     * Reads Open-Meteo's JSON. Throws if the fields it needs are missing.
     * [airJson] is the air quality reply, if one was fetched; a missing or
     * broken one only leaves the AQI out.
     */
    fun parse(json: String, units: Units, updated: LocalDateTime, airJson: String? = null): Weather {
        val root = JSONObject(json)
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        fun day(name: String): Double = daily.optJSONArray(name)?.optDouble(0, 0.0)?.takeUnless { it.isNaN() } ?: 0.0

        val code = current.getInt("weather_code")
        val rain = day("rain_sum") + day("showers_sum")
        val snow = day("snowfall_sum")
        val type = when {
            snow > 0 && rain > 0 -> PrecipType.MIX
            snow > 0 -> PrecipType.SNOW
            rain > 0 -> PrecipType.RAIN
            WeatherCodes.isSnow(code) -> PrecipType.SNOW
            else -> PrecipType.RAIN
        }
        val chance = daily.optJSONArray("precipitation_probability_max")?.let { if (it.isNull(0)) null else it.optInt(0) }
        return Weather(
            temperature = current.getDouble("temperature_2m"),
            humidity = current.getDouble("relative_humidity_2m").toInt(),
            code = code,
            isDay = current.optInt("is_day", 1) == 1,
            windSpeed = current.getDouble("wind_speed_10m"),
            windFrom = current.getDouble("wind_direction_10m"),
            precipChance = chance,
            precipAmount = if (type == PrecipType.SNOW) snow else day("precipitation_sum"),
            precipType = type,
            units = units,
            updated = updated,
            feelsLike = current.optDouble("apparent_temperature").takeUnless { it.isNaN() },
            uvIndex = current.optDouble("uv_index").takeUnless { it.isNaN() },
            aqi = parseAqi(airJson, AqiScale.forUnits(units)),
        )
    }
}
