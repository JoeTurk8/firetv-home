package com.joe.tvhome

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WeatherNow(
    val place: String,
    val temp: Int,
    val high: Int,
    val low: Int,
    val code: Int,
    val units: String,
) {
    val icon get() = icon(code)
    val text get() = describe(code)

    companion object {
        fun icon(code: Int) = when (code) {
            0 -> "☀"; 1, 2 -> "⛅"; 3 -> "☁"; 45, 48 -> "🌫"
            in 51..67, in 80..82 -> "🌧"; in 71..77, 85, 86 -> "❄"; in 95..99 -> "⛈"
            else -> "☁"
        }
        fun describe(code: Int) = when (code) {
            0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
            in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"; in 80..82 -> "Showers"
            85, 86 -> "Snow showers"; in 95..99 -> "Thunderstorms"; else -> ""
        }
    }
}

/** Weather from Open-Meteo (free, no account), refreshed every 15 minutes. */
object Weather {
    private val _now = MutableStateFlow<WeatherNow?>(null)
    val now: StateFlow<WeatherNow?> = _now
    @Volatile var lastError: String? = null
        private set

    private var started = false
    private val wake = MutableStateFlow(0)
    private var geoFor: String? = null
    private var geo: Triple<Double, Double, String>? = null

    fun start() {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (true) {
                val c = Store.config.value
                if (c.showWeather && c.weatherPlace.isNotBlank()) {
                    try { _now.value = load(c.weatherPlace.trim(), c.weatherUnits); lastError = null }
                    catch (e: Exception) { lastError = e.message ?: e.javaClass.simpleName }
                } else _now.value = null
                val before = wake.value
                var slept = 0L
                while (slept < 15 * 60_000L && wake.value == before) { delay(1000); slept += 1000 }
            }
        }
    }

    fun refresh() { wake.value++ }

    private fun get(url: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "TVApp/1.0")
        }
        return try { JSONObject(conn.inputStream.bufferedReader().use { it.readText() }) } finally { conn.disconnect() }
    }

    private fun locate(place: String): Triple<Double, Double, String> {
        if (place == geoFor) geo?.let { return it }
        val coords = Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*$").find(place)
        val found = if (coords != null) {
            Triple(coords.groupValues[1].toDouble(), coords.groupValues[2].toDouble(), place)
        } else {
            // Open-Meteo's geocoder takes a single name; "Boston, MA" works best as "Boston".
            val name = place.substringBefore(',').trim()
            val country = if (Regex("^\\d{5}$").matches(name)) "&countryCode=US" else ""
            val r = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en$country&name=" +
                URLEncoder.encode(name, "UTF-8"))
            val first = r.optJSONArray("results")?.optJSONObject(0)
            if (first != null) {
                Triple(first.getDouble("latitude"), first.getDouble("longitude"),
                    listOf(first.optString("name"), first.optString("admin1")).filter { it.isNotBlank() }.joinToString(", "))
            } else if (country.isNotEmpty()) {
                // US ZIP codes the geocoder doesn't know: ask Zippopotam.us instead.
                val z = get("https://api.zippopotam.us/us/$name").optJSONArray("places")?.optJSONObject(0)
                    ?: error("Couldn't find ZIP code $name")
                Triple(z.getString("latitude").toDouble(), z.getString("longitude").toDouble(),
                    "${z.optString("place name")}, ${z.optString("state abbreviation")}")
            } else error("Couldn't find \"$place\"")
        }
        geoFor = place; geo = found
        return found
    }

    private fun load(place: String, units: String): WeatherNow {
        val (lat, lon, name) = locate(place)
        val unit = if (units == "C") "celsius" else "fahrenheit"
        val r = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min" +
            "&temperature_unit=$unit&timezone=auto&forecast_days=1")
        val cur = r.getJSONObject("current")
        val daily = r.optJSONObject("daily")
        return WeatherNow(
            place = name,
            temp = Math.round(cur.getDouble("temperature_2m")).toInt(),
            high = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.let { Math.round(it).toInt() } ?: 0,
            low = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.let { Math.round(it).toInt() } ?: 0,
            code = cur.optInt("weather_code"),
            units = if (units == "C") "C" else "F",
        )
    }
}
