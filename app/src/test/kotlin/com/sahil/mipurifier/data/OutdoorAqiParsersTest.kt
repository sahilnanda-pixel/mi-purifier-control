package com.sahil.mipurifier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutdoorAqiParsersTest {

  @Test
  fun parseWaqiResponse_extractsStationDistanceAqiAndConvertedPm25() {
    val json = """
      {
        "status": "ok",
        "data": {
          "aqi": 198,
          "dominentpol": "pm25",
          "city": {
            "name": "National Institute of Malaria Research, Sector 8, Dwarka, Delhi",
            "geo": [28.4295, 77.0651]
          },
          "iaqi": {
            "pm25": { "v": 198.0 }
          },
          "time": { "s": "2026-12-06 12:30:00" }
        }
      }
    """.trimIndent()

    val reading = OutdoorAqiParsers.parseWaqiResponse(
      rawJson = json,
      purifierLat = 28.4595,
      purifierLon = 77.0266,
      fetchedAtMs = 1234L,
    )

    assertEquals(198, reading.aqi)
    assertEquals("National Institute of Malaria Research, Sector 8, Dwarka, Delhi", reading.stationName)
    assertTrue(reading.isPhysicalStation)
    assertEquals(122.5, reading.outdoorPm25!!, 0.2)
    assertNotNull(reading.distanceKm)
    assertTrue(reading.distanceKm!! in 3.0..8.0)
  }

  @Test
  fun parseWaqiResponse_fallsBackToDominantPm25WhenIaqiMissing() {
    val json = """
      {
        "status": "ok",
        "data": {
          "aqi": 150,
          "dominentpol": "pm25",
          "city": {
            "name": "Sector 51, Gurugram"
          }
        }
      }
    """.trimIndent()

    val reading = OutdoorAqiParsers.parseWaqiResponse(json, 28.45, 77.02, 100L)
    assertEquals(55.4, reading.outdoorPm25!!, 0.1)
  }

  @Test(expected = IllegalStateException::class)
  fun parseWaqiResponse_throwsOnInvalidKey() {
    OutdoorAqiParsers.parseWaqiResponse(
      rawJson = """{"status":"error","data":"Invalid key"}""",
      purifierLat = 28.4,
      purifierLon = 77.0,
      fetchedAtMs = 0L,
    )
  }

  @Test
  fun parseOpenMeteoResponse_marksAsAreaEstimate() {
    val json = """
      {
        "current": {
          "time": "2026-12-06T12:30",
          "us_aqi": 144,
          "pm2_5": 53.2
        }
      }
    """.trimIndent()

    val reading = OutdoorAqiParsers.parseOpenMeteoResponse(json, "Gurugram", 999L)
    assertEquals(144, reading.aqi)
    assertFalse(reading.isPhysicalStation)
    assertEquals("Gurugram (Area Estimate)", reading.stationName)
  }

  @Test
  fun parseCitySearch_readsLocations() {
    val json = """
      {
        "results": [
          {
            "name": "Gurugram",
            "admin1": "Haryana",
            "country": "India",
            "latitude": 28.46,
            "longitude": 77.03
          }
        ]
      }
    """.trimIndent()

    val cities = OutdoorAqiParsers.parseCitySearch(json)
    assertEquals(1, cities.size)
    assertEquals("Gurugram, Haryana, India", cities[0].displayLabel)
  }
}
