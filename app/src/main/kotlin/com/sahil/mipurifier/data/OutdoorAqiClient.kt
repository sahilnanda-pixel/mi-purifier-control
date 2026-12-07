package com.sahil.mipurifier.data

import com.sahil.mipurifier.protocol.CurveEvaluator
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class OutdoorAqiReading(
  val aqi: Int,
  val stationName: String,
  val distanceKm: Double?,
  val isPhysicalStation: Boolean,
  val outdoorPm25: Double?,
  val observedAt: String?,
  val fetchedAtEpochMs: Long,
)

data class CitySearchResult(
  val name: String,
  val region: String?,
  val country: String?,
  val latitude: Double,
  val longitude: Double,
) {
  val displayLabel: String
    get() = listOfNotNull(name, region?.takeIf { it.isNotBlank() }, country?.takeIf { it.isNotBlank() })
      .joinToString(", ")
}

interface OutdoorAqiDataSource {
  suspend fun searchCities(query: String): List<CitySearchResult>

  suspend fun fetchNearestStation(
    latitude: Double,
    longitude: Double,
    locationLabel: String,
    waqiToken: String,
  ): OutdoorAqiReading
}

/**
 * Fetches nearest ground monitoring station AQI via WAQI when a personal WAQI key is configured,
 * falling back seamlessly to keyless Open-Meteo area AQI when no key is set yet.
 */
class HttpOutdoorAqiClient(
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) : OutdoorAqiDataSource {

  override suspend fun searchCities(query: String): List<CitySearchResult> = withContext(Dispatchers.IO) {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return@withContext emptyList()
    val encoded = URLEncoder.encode(trimmed, "UTF-8")
    val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
    val body = httpGet(url)
    OutdoorAqiParsers.parseCitySearch(body)
  }

  override suspend fun fetchNearestStation(
    latitude: Double,
    longitude: Double,
    locationLabel: String,
    waqiToken: String,
  ): OutdoorAqiReading = withContext(Dispatchers.IO) {
    val cleanToken = waqiToken.trim()
    if (cleanToken.isNotEmpty()) {
      val latStr = String.format(Locale.US, "%.5f", latitude)
      val lonStr = String.format(Locale.US, "%.5f", longitude)
      val encodedToken = URLEncoder.encode(cleanToken, "UTF-8")
      val url = "https://api.waqi.info/feed/geo:$latStr;$lonStr/?token=$encodedToken"
      val body = httpGet(url)
      OutdoorAqiParsers.parseWaqiResponse(
        rawJson = body,
        purifierLat = latitude,
        purifierLon = longitude,
        fetchedAtMs = clockMs(),
      )
    } else {
      val latStr = String.format(Locale.US, "%.4f", latitude)
      val lonStr = String.format(Locale.US, "%.4f", longitude)
      val url = "https://air-quality-api.open-meteo.com/v1/air-quality" +
        "?latitude=$latStr&longitude=$lonStr&current=us_aqi,pm2_5"
      val body = httpGet(url)
      OutdoorAqiParsers.parseOpenMeteoResponse(
        rawJson = body,
        fallbackLabel = locationLabel.ifBlank { "Home Area" },
        fetchedAtMs = clockMs(),
      )
    }
  }

  private fun httpGet(urlString: String): String {
    val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 8_000
      readTimeout = 8_000
      setRequestProperty("Accept", "application/json")
    }
    return try {
      val status = conn.responseCode
      val stream = if (status in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
      if (status !in 200..299) {
        throw IllegalStateException("HTTP $status while fetching air quality data")
      }
      text
    } finally {
      conn.disconnect()
    }
  }
}

internal object OutdoorAqiParsers {
  private val json = Json { ignoreUnknownKeys = true }

  fun parseWaqiResponse(
    rawJson: String,
    purifierLat: Double,
    purifierLon: Double,
    fetchedAtMs: Long,
  ): OutdoorAqiReading {
    val root = json.parseToJsonElement(rawJson).jsonObject
    val status = root["status"]?.jsonPrimitive?.content
    if (status != "ok") {
      val errData = root["data"]?.jsonPrimitive?.content ?: "Unable to fetch WAQI station"
      throw IllegalStateException("WAQI: $errData")
    }
    val data = root["data"]?.jsonObject ?: throw IllegalStateException("Missing WAQI data payload")
    val aqi = data["aqi"]?.jsonPrimitive?.intOrNull
      ?: throw IllegalStateException("Station reported no numeric AQI")

    val cityObj = data["city"] as? JsonObject
    val stationName = cityObj?.get("name")?.jsonPrimitive?.content ?: "Nearest WAQI Station"
    val geoArr = cityObj?.get("geo") as? JsonArray
    val stationLat = geoArr?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
    val stationLon = geoArr?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
    val distanceKm = if (stationLat != null && stationLon != null) {
      haversineKm(purifierLat, purifierLon, stationLat, stationLon)
    } else {
      null
    }

    val iaqi = data["iaqi"] as? JsonObject
    val pm25Aqi = (iaqi?.get("pm25") as? JsonObject)?.get("v")?.jsonPrimitive?.doubleOrNull
    val dominantPol = data["dominentpol"]?.jsonPrimitive?.content
    val pm25UgM3 = pm25Aqi?.let { CurveEvaluator.waqiAqiToPm25(it) }
      ?: if (dominantPol == "pm25") CurveEvaluator.waqiAqiToPm25(aqi.toDouble()) else null
    val observedAt = (data["time"] as? JsonObject)?.get("s")?.jsonPrimitive?.content

    return OutdoorAqiReading(
      aqi = aqi,
      stationName = stationName,
      distanceKm = distanceKm,
      isPhysicalStation = true,
      outdoorPm25 = pm25UgM3,
      observedAt = observedAt,
      fetchedAtEpochMs = fetchedAtMs,
    )
  }

  fun parseOpenMeteoResponse(
    rawJson: String,
    fallbackLabel: String,
    fetchedAtMs: Long,
  ): OutdoorAqiReading {
    val root = json.parseToJsonElement(rawJson).jsonObject
    val current = root["current"]?.jsonObject
      ?: throw IllegalStateException("Open-Meteo response missing current air quality")
    val aqi = current["us_aqi"]?.jsonPrimitive?.intOrNull
      ?: throw IllegalStateException("Open-Meteo returned no US AQI")
    val pm25 = current["pm2_5"]?.jsonPrimitive?.doubleOrNull
    val time = current["time"]?.jsonPrimitive?.content
    return OutdoorAqiReading(
      aqi = aqi,
      stationName = "$fallbackLabel (Area Estimate)",
      distanceKm = null,
      isPhysicalStation = false,
      outdoorPm25 = pm25,
      observedAt = time,
      fetchedAtEpochMs = fetchedAtMs,
    )
  }

  fun parseCitySearch(rawJson: String): List<CitySearchResult> {
    val root = json.parseToJsonElement(rawJson).jsonObject
    val results = root["results"] as? JsonArray ?: return emptyList()
    return results.mapNotNull { elem ->
      val obj = elem.jsonObject
      val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
      val lat = obj["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
      val lon = obj["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
      CitySearchResult(
        name = name,
        region = obj["admin1"]?.jsonPrimitive?.content,
        country = obj["country"]?.jsonPrimitive?.content,
        latitude = lat,
        longitude = lon,
      )
    }
  }

  fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusKm = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
      cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return earthRadiusKm * c
  }
}
