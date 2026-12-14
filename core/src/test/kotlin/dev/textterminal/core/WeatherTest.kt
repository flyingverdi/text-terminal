package dev.textterminal.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val updated = LocalDateTime.of(2026, 12, 9, 23, 5)

private fun sample(
    code: Int = 2,
    precipChance: Int? = 40,
    amount: Double = 0.02,
    type: PrecipType = PrecipType.RAIN,
    units: Units = Units.IMPERIAL,
) = Weather(34.4, 62, code, true, 8.3, 45.0, precipChance, amount, type, units, updated)

class WeatherFormatTest {
    @Test
    fun headerLines() {
        assertEquals("☁︎ 34°F pt cloudy rh62%", WeatherFormat.line1(sample()))
        assertEquals("☂︎ 40% .02in 8mph NE", WeatherFormat.line2(sample()))
    }

    @Test
    fun wettestLongestLineStillFits() {
        val w = sample(code = 99, amount = 1.25, type = PrecipType.MIX).copy(temperature = -12.0, humidity = 100, windSpeed = 45.0, windFrom = 22.5)
        fun visible(s: String) = WeatherFormat.visibleLength(s)
        assertTrue(visible(WeatherFormat.line1(w)) <= WeatherFormat.LINE_WIDTH, WeatherFormat.line1(w))
        assertTrue(visible(WeatherFormat.line2(w.copy(precipChance = 100))) <= WeatherFormat.LINE_WIDTH, WeatherFormat.line2(w))
        val metric = w.copy(units = Units.METRIC, precipAmount = 12.5, windSpeed = 40.0, windFrom = 247.5, precipChance = 100)
        assertEquals("\u2602\uFE0E\u2744\uFE0E 100% 40km/h WSW", WeatherFormat.line2(metric))
        assertEquals("\u26A1\uFE0E -12°F hail storm", WeatherFormat.line1(w))
    }

    @Test
    fun thirdLineHasFeelsLikeUvAndAqi() {
        val w = sample().copy(feelsLike = 28.6, uvIndex = 3.4, aqi = 42)
        assertEquals("feels 29°F uv3 aqi42", WeatherFormat.line3(w))
        assertEquals("uv3 aqi42", WeatherFormat.line3(w.copy(feelsLike = null)))
        assertNull(WeatherFormat.line3(sample()))
        val worst = w.copy(feelsLike = -40.0, uvIndex = 11.0, aqi = 500)
        assertTrue(WeatherFormat.visibleLength(WeatherFormat.line3(worst)!!) <= WeatherFormat.LINE_WIDTH)
    }

    @Test
    fun detailsIncludeTheNewValues() {
        val lines = WeatherFormat.details(sample().copy(feelsLike = 28.6, uvIndex = 6.2, aqi = 160))
        assertTrue("feels    29°F" in lines)
        assertTrue("uv       6 high" in lines)
        assertTrue("aqi      160 unhealthy" in lines)
        val worst = WeatherFormat.details(sample().copy(feelsLike = -40.0, uvIndex = 11.0, aqi = 500))
        worst.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }

    @Test
    fun aqiAndUvBands() {
        assertEquals("good", AqiScale.US.describe(50))
        assertEquals("sensitive", AqiScale.US.describe(101))
        assertEquals(5, AqiScale.US.level(350))
        assertEquals("fair", AqiScale.EU.describe(35))
        assertEquals(AqiScale.EU, AqiScale.forUnits(Units.METRIC))
        assertEquals("low", UvIndex.describe(2))
        assertEquals("extreme", UvIndex.describe(11))
        (0..600).forEach { assertTrue(AqiScale.US.describe(it).length <= 9) }
    }

    @Test
    fun precipSymbolShowsTheType() {
        assertTrue(WeatherFormat.line2(sample(type = PrecipType.SNOW)).startsWith("❄"))
        assertTrue(WeatherFormat.line2(sample(type = PrecipType.MIX)).startsWith("☂\uFE0E❄"))
    }

    @Test
    fun dryDayLeavesOutTheAmount() {
        assertEquals("☂︎ 0% 8mph NE", WeatherFormat.line2(sample(precipChance = 0, amount = 0.0)))
    }

    @Test
    fun unknownChance() {
        assertEquals("☂︎ ?% 8mph NE", WeatherFormat.line2(sample(precipChance = null, amount = 0.0)))
    }

    @Test
    fun metric() {
        val w = sample(units = Units.METRIC, amount = 0.4)
        assertEquals("☂︎ 40% 0.4mm 8km/h NE", WeatherFormat.line2(w))
    }

    @Test
    fun compass() {
        assertEquals("N", WeatherFormat.compass(0.0))
        assertEquals("N", WeatherFormat.compass(355.0))
        assertEquals("NE", WeatherFormat.compass(45.0))
        assertEquals("WSW", WeatherFormat.compass(247.5))
    }

    @Test
    fun amounts() {
        assertEquals(".02in", WeatherFormat.amount(0.02, Units.IMPERIAL))
        assertEquals("1.20in", WeatherFormat.amount(1.2, Units.IMPERIAL))
        assertEquals("3.5mm", WeatherFormat.amount(3.46, Units.METRIC))
    }

    @Test
    fun detailsFitTheScreen() {
        val lines = WeatherFormat.details(sample())
        assertEquals("wind     8mph NE", lines[3])
        assertEquals("updated  11:05 PM", lines.last())
        lines.forEach { assertTrue(it.length <= 22, "too wide: $it") }
    }

    @Test
    fun everyCodeHasAShortNameAndASymbol() {
        val codes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)
        codes.forEach {
            assertTrue(WeatherCodes.describe(it).length <= 11, "too long: $it")
            assertTrue(WeatherCodes.describe(it) != "unknown", "no name: $it")
        }
        assertEquals("☾︎", WeatherCodes.symbol(0, isDay = false))
        assertEquals("❄︎", WeatherCodes.symbol(73, isDay = true))
        assertEquals("⚡︎", WeatherCodes.symbol(95, isDay = true))
    }

    @Test
    fun unitsByCountry() {
        assertEquals(Units.IMPERIAL, Units.forCountry("us"))
        assertEquals(Units.METRIC, Units.forCountry("DE"))
    }
}

class OpenMeteoTest {
    private val json = """
        {"current":{"time":"2026-12-09T23:00","temperature_2m":34.4,"relative_humidity_2m":62,
          "weather_code":3,"is_day":0,"wind_speed_10m":8.3,"wind_direction_10m":45},
         "daily":{"time":["2026-12-09"],"precipitation_probability_max":[40],"precipitation_sum":[0.02],
          "rain_sum":[0.02],"showers_sum":[0.0],"snowfall_sum":[0.0]}}
    """.trimIndent()

    @Test
    fun parsesCurrentAndDaily() {
        val w = OpenMeteo.parse(json, Units.IMPERIAL, updated)
        assertEquals(34.4, w.temperature)
        assertEquals(62, w.humidity)
        assertEquals(3, w.code)
        assertEquals(false, w.isDay)
        assertEquals(40, w.precipChance)
        assertEquals(0.02, w.precipAmount)
        assertEquals(PrecipType.RAIN, w.precipType)
    }

    @Test
    fun snowUsesSnowDepth() {
        val snowy = json.replace("\"snowfall_sum\":[0.0]", "\"snowfall_sum\":[1.5]").replace("\"rain_sum\":[0.02]", "\"rain_sum\":[0.0]")
        val w = OpenMeteo.parse(snowy, Units.IMPERIAL, updated)
        assertEquals(PrecipType.SNOW, w.precipType)
        assertEquals(1.5, w.precipAmount)
    }

    @Test
    fun rainAndSnowIsAMix() {
        val mixed = json.replace("\"snowfall_sum\":[0.0]", "\"snowfall_sum\":[0.5]")
        assertEquals(PrecipType.MIX, OpenMeteo.parse(mixed, Units.IMPERIAL, updated).precipType)
    }

    @Test
    fun missingChanceIsNull() {
        val noChance = json.replace("\"precipitation_probability_max\":[40]", "\"precipitation_probability_max\":[null]")
        assertNull(OpenMeteo.parse(noChance, Units.IMPERIAL, updated).precipChance)
    }

    @Test
    fun parsesFeelsLikeUvAndAqi() {
        val withExtras = json.replace("\"weather_code\"", "\"apparent_temperature\":28.6,\"uv_index\":0.0,\"weather_code\"")
        val air = """{"current":{"time":"2026-12-09T23:00","us_aqi":42}}"""
        val w = OpenMeteo.parse(withExtras, Units.IMPERIAL, updated, air)
        assertEquals(28.6, w.feelsLike)
        assertEquals(0.0, w.uvIndex)
        assertEquals(42, w.aqi)
        assertEquals(AqiScale.US, w.aqiScale)
    }

    @Test
    fun missingExtrasAreNull() {
        val w = OpenMeteo.parse(json, Units.IMPERIAL, updated, "not json")
        assertNull(w.feelsLike)
        assertNull(w.uvIndex)
        assertNull(w.aqi)
        assertNull(OpenMeteo.parseAqi("""{"current":{"us_aqi":null}}""", AqiScale.US))
        assertNull(OpenMeteo.parseAqi(null, AqiScale.US))
    }

    @Test
    fun airQualityUrlAsksForTheScale() {
        val url = OpenMeteo.airQualityUrl(39.7392, -104.9903, AqiScale.US)
        assertTrue(url.startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=39.74&longitude=-104.99"))
        assertTrue("current=us_aqi" in url)
        assertTrue("apparent_temperature" in OpenMeteo.url(1.0, 1.0, Units.METRIC))
        assertTrue("uv_index" in OpenMeteo.url(1.0, 1.0, Units.METRIC))
    }

    @Test
    fun brokenJsonThrows() {
        assertFailsWith<Exception> { OpenMeteo.parse("{}", Units.IMPERIAL, updated) }
    }

    @Test
    fun urlAsksForTheRightUnits() {
        val url = OpenMeteo.url(39.7392, -104.9903, Units.IMPERIAL)
        assertTrue("latitude=39.74&longitude=-104.99" in url)
        assertTrue("temperature_unit=fahrenheit" in url)
        assertTrue("fahrenheit" !in OpenMeteo.url(52.5, 13.4, Units.METRIC))
    }
}
