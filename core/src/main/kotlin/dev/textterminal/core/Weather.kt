package dev.textterminal.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class Units(val temp: String, val speed: String, val precip: String, val query: String) {
    IMPERIAL("°F", "mph", "in", "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch"),
    METRIC("°C", "km/h", "mm", ""),
    ;

    companion object {
        /** Imperial for the US (and the two other countries that use it), metric elsewhere. */
        fun forCountry(country: String): Units = if (country.uppercase() in setOf("US", "LR", "MM")) IMPERIAL else METRIC
    }
}

/** What the sky is doing, for the symbol and its colour. */
enum class Sky { CLEAR, CLOUDY, FOG, RAIN, SNOW, STORM }

enum class PrecipType(val word: String) { RAIN("rain"), SNOW("snow"), MIX("mix") }

/** Current conditions plus today's precipitation outlook. */
data class Weather(
    val temperature: Double,
    val humidity: Int,
    /** WMO weather code, as Open-Meteo reports it. */
    val code: Int,
    val isDay: Boolean,
    val windSpeed: Double,
    /** Degrees the wind blows from, 0 = north. */
    val windFrom: Double,
    /** Today's highest chance of precipitation, 0 to 100, if known. */
    val precipChance: Int?,
    /** Today's precipitation: liquid for rain, snow depth for snow. */
    val precipAmount: Double,
    val precipType: PrecipType,
    val units: Units,
    val updated: LocalDateTime,
)

object WeatherCodes {
    /** Short names, at most 11 characters, so the line fits the Jelly Star screen. */
    fun describe(code: Int): String = when (code) {
        0 -> "clear"
        1 -> "mostly clr"
        2 -> "pt cloudy"
        3 -> "overcast"
        45, 48 -> "fog"
        51, 53, 55 -> "drizzle"
        56, 57 -> "frz drizzle"
        61 -> "lt rain"
        63 -> "rain"
        65 -> "heavy rain"
        66, 67 -> "frz rain"
        71 -> "lt snow"
        73 -> "snow"
        75 -> "heavy snow"
        77 -> "snow grains"
        80, 81, 82 -> "showers"
        85, 86 -> "snow shwrs"
        95 -> "t-storm"
        96, 99 -> "hail storm"
        else -> "unknown"
    }

    fun sky(code: Int): Sky = when (code) {
        0, 1 -> Sky.CLEAR
        2, 3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        95, 96, 99 -> Sky.STORM
        in 51..67, in 80..82 -> Sky.RAIN
        else -> Sky.CLOUDY
    }

    fun isSnow(code: Int) = sky(code) == Sky.SNOW

    /**
     * A plain one-colour symbol. U+FE0E asks for the text form, so phones that
     * would draw a colour emoji draw the outline glyph instead.
     */
    fun symbol(code: Int, isDay: Boolean): String = when (sky(code)) {
        Sky.CLEAR -> if (isDay) "☀︎" else "☾︎"
        Sky.CLOUDY -> "☁︎"
        Sky.FOG -> "≡"
        Sky.RAIN -> "☂︎"
        Sky.SNOW -> "❄︎"
        Sky.STORM -> "⚡︎"
    }
}

object WeatherFormat {
    private val compassPoints = listOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
    )

    /** Where the wind comes from, as a 16-point compass name. */
    fun compass(fromDegrees: Double): String = compassPoints[(((fromDegrees % 360 + 360) % 360) / 22.5).roundToInt() % 16]

    fun amount(value: Double, units: Units): String = when (units) {
        Units.IMPERIAL -> String.format(Locale.US, "%.2f", value).removePrefix("0") + "in"
        Units.METRIC -> String.format(Locale.US, "%.1f", value) + "mm"
    }

    private fun temp(w: Weather) = "${w.temperature.roundToInt()}${w.units.temp}"
    private fun speed(w: Weather) = "${w.windSpeed.roundToInt()}${w.units.speed}"

    /**
     * The most a home screen weather line shows: 24 characters fit the Jelly
     * Star at 15sp, less one because the weather symbols come from a fallback
     * font and can draw wider than a letter.
     */
    const val LINE_WIDTH = 23

    /** Length on screen: U+FE0E (text style) takes no space. */
    fun visibleLength(s: String) = s.replace("\uFE0E", "").length

    /** `☁ 34°F pt cloudy rh62%`; the humidity is left off when the line would not fit. */
    fun line1(w: Weather): String {
        val line = "${WeatherCodes.symbol(w.code, w.isDay)} ${temp(w)} ${WeatherCodes.describe(w.code)}"
        val rh = " rh${w.humidity}%"
        return if (visibleLength(line + rh) <= LINE_WIDTH) line + rh else line
    }

    /**
     * `☂ 40% .02in 8mph NE`. The symbol gives the precipitation type (☂ rain,
     * ❄ snow, both for a mix), which keeps the line inside the screen. The wind
     * is named by where it comes from, as forecasts do; arrows were drawn from
     * a fallback font and looked small.
     */
    fun line2(w: Weather): String {
        val chance = w.precipChance?.let { "$it%" } ?: "?%"
        val precip = if (w.precipAmount > 0) " ${amount(w.precipAmount, w.units)}" else ""
        val full = "${precipSymbol(w.precipType)} $chance$precip ${speed(w)} ${compass(w.windFrom)}"
        // The amount is in `weather` too, so it goes first when space runs out.
        return if (visibleLength(full) <= LINE_WIDTH) full else "${precipSymbol(w.precipType)} $chance ${speed(w)} ${compass(w.windFrom)}"
    }

    fun precipSymbol(type: PrecipType): String = when (type) {
        PrecipType.RAIN -> "☂\uFE0E"
        PrecipType.SNOW -> "❄\uFE0E"
        PrecipType.MIX -> "☂\uFE0E❄\uFE0E"
    }

    private val timeFormat = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)

    /** Every value spelled out, for the `weather` command. Each at most 22 characters. */
    fun details(w: Weather): List<String> = listOfNotNull(
        "now      ${temp(w)}",
        "sky      ${WeatherCodes.describe(w.code)}",
        "humidity ${w.humidity}%",
        "wind     ${speed(w)} ${compass(w.windFrom)}",
        "precip   ${w.precipChance?.let { "$it%" } ?: "?"} today",
        if (w.precipAmount > 0) "         ${amount(w.precipAmount, w.units)} ${w.precipType.word}" else null,
        "updated  ${w.updated.format(timeFormat)}",
    )
}
