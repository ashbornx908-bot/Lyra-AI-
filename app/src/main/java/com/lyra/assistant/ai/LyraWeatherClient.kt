package com.lyra.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

data class WeatherInfo(
    val location: String,
    val tempC: Double,
    val humidity: Int,
    val condition: String,
    val tip: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val tempLabel: String get() = "${tempC.roundToInt()}°C"
}

/**
 * Fetches live weather for Umrangso, Assam using the free Open-Meteo API (no API key needed).
 */
object LyraWeatherClient {

    private const val LAT = 25.51
    private const val LON = 92.73
    private const val ENDPOINT =
        "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&timezone=Asia%2FKolkata"

    suspend fun fetchUmrangsoWeather(): WeatherInfo? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(ENDPOINT)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val current = JSONObject(raw).getJSONObject("current")
            val temp = current.optDouble("temperature_2m", 0.0)
            val humidity = current.optInt("relative_humidity_2m", 0)
            val code = current.optInt("weather_code", 0)
            val condition = weatherCodeToLabel(code)
            val tip = hinglishTip(temp, code)
            WeatherInfo(
                location = "Umrangso",
                tempC = temp,
                humidity = humidity,
                condition = condition,
                tip = tip
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun weatherCodeToLabel(code: Int): String = when (code) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Foggy"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Pleasant"
    }

    private fun hinglishTip(temp: Double, code: Int): String = when {
        code in 95..99 -> "Bijli chamak sakti hai, andar rehna best hai!"
        code in 51..67 || code in 80..82 -> "Umrangso mein baarish hai, chhata rakh lena!"
        code in 45..48 -> "Thodi dhund hai aaj, aaram se nikalna."
        temp >= 32.0 -> "Garmi hai aaj, paani peete rehna!"
        temp <= 15.0 -> "Thand hai Umrangso mein, jacket pehen lena!"
        else -> "Umrangso ka mausam mast hai, padhai ke liye perfect!"
    }
}
