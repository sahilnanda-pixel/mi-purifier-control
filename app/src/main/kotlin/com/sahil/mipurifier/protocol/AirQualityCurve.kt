package com.sahil.mipurifier.protocol

import kotlin.math.abs
import kotlin.math.roundToInt

enum class AqiBandId(val storageKey: String) {
  GOOD("good"),
  MODERATE("mod"),
  SENSITIVE_GROUPS("usg"),
  UNHEALTHY("unh"),
  VERY_UNHEALTHY("vunh"),
  HAZARDOUS("haz"),
}

data class AqiBandMeta(
  val id: AqiBandId,
  val label: String,
  val aqiRangeLabel: String,
  val aqiMin: Int,
  val aqiMax: Int,
  val pmMin: Double,
  val pmMax: Double,
  val pmRangeLabel: String,
  val accentColorHex: Long,
  val bgColorHex: Long,
  val inkColorHex: Long,
)

data class CurveBandSetting(
  val bandId: AqiBandId,
  val minLevel: Int,
  val maxLevel: Int,
)

data class CurveEvaluation(
  val band: AqiBandMeta,
  val setting: CurveBandSetting,
  val targetLevel: Int,
  val targetRpm: Int,
)

data class CurveDecisionState(
  val lastAppliedLevel: Int? = null,
  val lastAppliedPm25: Double? = null,
  val lastChangeEpochMs: Long = 0L,
)

enum class VentilationAdvice(val shortText: String) {
  KEEP_CLOSED("Outside dirtier · Keep closed"),
  SAFE_TO_OPEN("Outside cleaner · Safe to open"),
  SIMILAR("Matches indoor air"),
}

/**
 * Exact 6-band US EPA PM2.5 / AQI color palette and Keep-<50 aggressive curve math.
 */
object AirQualityBands {

  val ALL: List<AqiBandMeta> = listOf(
    AqiBandMeta(
      id = AqiBandId.GOOD,
      label = "Good",
      aqiRangeLabel = "0–50",
      aqiMin = 0,
      aqiMax = 50,
      pmMin = 0.0,
      pmMax = 12.0,
      pmRangeLabel = "0–12.0",
      accentColorHex = 0xFFA5C965,
      bgColorHex = 0xFFEEF6DC,
      inkColorHex = 0xFF2C4309,
    ),
    AqiBandMeta(
      id = AqiBandId.MODERATE,
      label = "Moderate",
      aqiRangeLabel = "51–100",
      aqiMin = 51,
      aqiMax = 100,
      pmMin = 12.1,
      pmMax = 35.4,
      pmRangeLabel = "12.1–35.4",
      accentColorHex = 0xFFF0D067,
      bgColorHex = 0xFFFDF6D8,
      inkColorHex = 0xFF564104,
    ),
    AqiBandMeta(
      id = AqiBandId.SENSITIVE_GROUPS,
      label = "Sensitive Groups",
      aqiRangeLabel = "101–150",
      aqiMin = 101,
      aqiMax = 150,
      pmMin = 35.5,
      pmMax = 55.4,
      pmRangeLabel = "35.5–55.4",
      accentColorHex = 0xFFF49457,
      bgColorHex = 0xFFFDEADD,
      inkColorHex = 0xFF6B2C05,
    ),
    AqiBandMeta(
      id = AqiBandId.UNHEALTHY,
      label = "Unhealthy",
      aqiRangeLabel = "151–200",
      aqiMin = 151,
      aqiMax = 200,
      pmMin = 55.5,
      pmMax = 150.4,
      pmRangeLabel = "55.5–150.4",
      accentColorHex = 0xFFE86869,
      bgColorHex = 0xFFFCE2E2,
      inkColorHex = 0xFF6B1516,
    ),
    AqiBandMeta(
      id = AqiBandId.VERY_UNHEALTHY,
      label = "Very Unhealthy",
      aqiRangeLabel = "201–300",
      aqiMin = 201,
      aqiMax = 300,
      pmMin = 150.5,
      pmMax = 250.4,
      pmRangeLabel = "150.5–250.4",
      accentColorHex = 0xFF9C78B5,
      bgColorHex = 0xFFEFE7F5,
      inkColorHex = 0xFF412257,
    ),
    AqiBandMeta(
      id = AqiBandId.HAZARDOUS,
      label = "Hazardous",
      aqiRangeLabel = "301+",
      aqiMin = 301,
      aqiMax = 500,
      pmMin = 250.5,
      pmMax = 300.0,
      pmRangeLabel = "250.5+",
      accentColorHex = 0xFF987480,
      bgColorHex = 0xFFEFE7EA,
      inkColorHex = 0xFF452731,
    ),
  )

  fun forPm25(pm25: Double): AqiBandMeta =
    ALL.firstOrNull { it.id == AqiBandId.HAZARDOUS || pm25 <= it.pmMax } ?: ALL.last()

  fun forAqi(aqi: Int): AqiBandMeta =
    ALL.firstOrNull { it.id == AqiBandId.HAZARDOUS || aqi <= it.aqiMax } ?: ALL.last()

  fun defaultKeepUnder50(): List<CurveBandSetting> = listOf(
    CurveBandSetting(AqiBandId.GOOD, minLevel = 1, maxLevel = 3),
    CurveBandSetting(AqiBandId.MODERATE, minLevel = 4, maxLevel = 10),
    CurveBandSetting(AqiBandId.SENSITIVE_GROUPS, minLevel = 11, maxLevel = 14),
    CurveBandSetting(AqiBandId.UNHEALTHY, minLevel = 14, maxLevel = 14),
    CurveBandSetting(AqiBandId.VERY_UNHEALTHY, minLevel = 14, maxLevel = 14),
    CurveBandSetting(AqiBandId.HAZARDOUS, minLevel = 14, maxLevel = 14),
  )

  fun balancedEpa(): List<CurveBandSetting> = listOf(
    CurveBandSetting(AqiBandId.GOOD, minLevel = 0, maxLevel = 2),
    CurveBandSetting(AqiBandId.MODERATE, minLevel = 3, maxLevel = 5),
    CurveBandSetting(AqiBandId.SENSITIVE_GROUPS, minLevel = 6, maxLevel = 8),
    CurveBandSetting(AqiBandId.UNHEALTHY, minLevel = 9, maxLevel = 11),
    CurveBandSetting(AqiBandId.VERY_UNHEALTHY, minLevel = 12, maxLevel = 13),
    CurveBandSetting(AqiBandId.HAZARDOUS, minLevel = 14, maxLevel = 14),
  )

  fun serializeSettings(settings: List<CurveBandSetting>): String =
    settings.joinToString(";") { "${it.bandId.storageKey}:${it.minLevel}:${it.maxLevel}" }

  fun deserializeSettings(raw: String?): List<CurveBandSetting> {
    if (raw.isNullOrBlank()) return defaultKeepUnder50()
    val parsed = raw.split(";").mapNotNull { entry ->
      val parts = entry.split(":")
      if (parts.size != 3) return@mapNotNull null
      val id = AqiBandId.entries.firstOrNull { it.storageKey == parts[0] } ?: return@mapNotNull null
      val min = parts[1].toIntOrNull()?.coerceIn(0, 14) ?: return@mapNotNull null
      val max = parts[2].toIntOrNull()?.coerceIn(min, 14) ?: return@mapNotNull null
      CurveBandSetting(id, min, max)
    }.associateBy { it.bandId }

    val defaults = defaultKeepUnder50()
    return defaults.map { fallback -> parsed[fallback.bandId] ?: fallback }
  }
}

object CurveEvaluator {
  const val HYSTERESIS_PM_DELTA = 3.0
  const val HOLD_DURATION_MS = 30_000L
  const val TARGET_CEILING_PM25 = 50.0

  fun levelToApproxRpm(level: Int): Int {
    val clamped = level.coerceIn(0, 14)
    val raw = 350.0 + (clamped / 14.0) * 1850.0
    return ((raw + 5.0) / 10.0).toInt() * 10
  }

  fun evaluate(pm25: Double, settings: List<CurveBandSetting>): CurveEvaluation {
    val clampedPm = pm25.coerceAtLeast(0.0)
    val band = AirQualityBands.forPm25(clampedPm)
    val setting = settings.firstOrNull { it.bandId == band.id }
      ?: AirQualityBands.defaultKeepUnder50().first { it.bandId == band.id }

    // Reach configured max by 50 ug/m3 when Sensitive Groups ramps to Level 14.
    val effectiveMax = if (band.id == AqiBandId.SENSITIVE_GROUPS && setting.maxLevel == 14) {
      TARGET_CEILING_PM25
    } else {
      band.pmMax
    }
    val span = (effectiveMax - band.pmMin).coerceAtLeast(0.1)
    val fraction = ((clampedPm - band.pmMin) / span).coerceIn(0.0, 1.0)
    val level = (setting.minLevel + fraction * (setting.maxLevel - setting.minLevel)).roundToInt()
      .coerceIn(0, 14)

    return CurveEvaluation(
      band = band,
      setting = setting,
      targetLevel = level,
      targetRpm = levelToApproxRpm(level),
    )
  }

  /**
   * Applies ±3 ug/m3 hysteresis and 30s hold duration so the fan doesn't oscillate near borders.
   * Escalates immediately when reaching the 50 ug/m3 ceiling if speed needs to increase.
   */
  fun shouldApplyUpdate(
    pm25: Double,
    targetLevel: Int,
    state: CurveDecisionState,
    nowEpochMs: Long,
  ): Boolean {
    val prevLevel = state.lastAppliedLevel ?: return true
    if (targetLevel == prevLevel) return false

    if (pm25 >= TARGET_CEILING_PM25 && targetLevel > prevLevel) {
      return true
    }

    val heldLongEnough = (nowEpochMs - state.lastChangeEpochMs) >= HOLD_DURATION_MS
    val prevPm = state.lastAppliedPm25 ?: pm25
    val movedBeyondHysteresis = abs(pm25 - prevPm) >= HYSTERESIS_PM_DELTA
    return heldLongEnough && movedBeyondHysteresis
  }

  /** Converts instantaneous room PM2.5 (ug/m3) to approximate US AQI for indoor/outdoor comparison. */
  fun pm25ToApproxUsAqi(pm25: Int): Int {
    val c = pm25.coerceAtLeast(0).toDouble()
    data class Breakpoint(val cLow: Double, val cHigh: Double, val iLow: Int, val iHigh: Int)
    val table = listOf(
      Breakpoint(0.0, 12.0, 0, 50),
      Breakpoint(12.1, 35.4, 51, 100),
      Breakpoint(35.5, 55.4, 101, 150),
      Breakpoint(55.5, 150.4, 151, 200),
      Breakpoint(150.5, 250.4, 201, 300),
      Breakpoint(250.5, 500.4, 301, 500),
    )
    val bp = table.firstOrNull { c <= it.cHigh } ?: table.last()
    val clampedC = c.coerceIn(bp.cLow, bp.cHigh)
    val ratio = (clampedC - bp.cLow) / (bp.cHigh - bp.cLow).coerceAtLeast(0.1)
    return (ratio * (bp.iHigh - bp.iLow) + bp.iLow).roundToInt()
  }

  /**
   * Converts WAQI PM2.5 US EPA AQI sub-index back to ug/m3 using current May 2024 EPA breakpoints.
   */
  fun waqiAqiToPm25(aqi: Double): Double {
    val idx = aqi.coerceAtLeast(0.0)
    data class Breakpoint(val cLow: Double, val cHigh: Double, val iLow: Double, val iHigh: Double)
    val table = listOf(
      Breakpoint(0.0, 9.0, 0.0, 50.0),
      Breakpoint(9.1, 35.4, 51.0, 100.0),
      Breakpoint(35.5, 55.4, 101.0, 150.0),
      Breakpoint(55.5, 125.4, 151.0, 200.0),
      Breakpoint(125.5, 225.4, 201.0, 300.0),
      Breakpoint(225.5, 325.4, 301.0, 500.0),
    )
    val bp = table.firstOrNull { idx <= it.iHigh } ?: table.last()
    val effectiveIdx = if (idx > bp.iHigh) idx else idx.coerceAtLeast(bp.iLow)
    val ratio = (effectiveIdx - bp.iLow) / (bp.iHigh - bp.iLow).coerceAtLeast(1.0)
    return bp.cLow + ratio * (bp.cHigh - bp.cLow)
  }

  fun computeVentilationAdvice(roomPm25: Int?, outdoorAqi: Int?): VentilationAdvice? {
    if (roomPm25 == null || outdoorAqi == null) return null
    val indoorAqi = pm25ToApproxUsAqi(roomPm25)
    return when {
      outdoorAqi > indoorAqi + 15 -> VentilationAdvice.KEEP_CLOSED
      outdoorAqi < indoorAqi - 10 -> VentilationAdvice.SAFE_TO_OPEN
      else -> VentilationAdvice.SIMILAR
    }
  }
}
