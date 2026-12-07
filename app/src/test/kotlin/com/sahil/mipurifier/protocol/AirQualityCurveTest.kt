package com.sahil.mipurifier.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AirQualityCurveTest {

  @Test
  fun bands_matchExactImageThresholds() {
    assertEquals(AqiBandId.GOOD, AirQualityBands.forPm25(0.0).id)
    assertEquals(AqiBandId.GOOD, AirQualityBands.forPm25(12.0).id)
    assertEquals(AqiBandId.MODERATE, AirQualityBands.forPm25(12.1).id)
    assertEquals(AqiBandId.MODERATE, AirQualityBands.forPm25(35.4).id)
    assertEquals(AqiBandId.SENSITIVE_GROUPS, AirQualityBands.forPm25(35.5).id)
    assertEquals(AqiBandId.SENSITIVE_GROUPS, AirQualityBands.forPm25(55.4).id)
    assertEquals(AqiBandId.UNHEALTHY, AirQualityBands.forPm25(55.5).id)
    assertEquals(AqiBandId.UNHEALTHY, AirQualityBands.forPm25(150.4).id)
    assertEquals(AqiBandId.VERY_UNHEALTHY, AirQualityBands.forPm25(150.5).id)
    assertEquals(AqiBandId.VERY_UNHEALTHY, AirQualityBands.forPm25(250.4).id)
    assertEquals(AqiBandId.HAZARDOUS, AirQualityBands.forPm25(250.5).id)
  }

  @Test
  fun keepUnder50Defaults_reachesMaxLevelBy50() {
    val bands = AirQualityBands.defaultKeepUnder50()

    val at10 = CurveEvaluator.evaluate(10.0, bands)
    assertTrue(at10.targetLevel in 1..3)

    val at30 = CurveEvaluator.evaluate(30.0, bands)
    assertTrue(at30.targetLevel in 6..10)

    val at50 = CurveEvaluator.evaluate(50.0, bands)
    assertEquals(14, at50.targetLevel)

    val at80 = CurveEvaluator.evaluate(80.0, bands)
    assertEquals(14, at80.targetLevel)
  }

  @Test
  fun hysteresis_preventsRapidFlappingAndEscalatesAt50() {
    val state = CurveDecisionState(
      lastAppliedLevel = 8,
      lastAppliedPm25 = 30.0,
      lastChangeEpochMs = 1_000L,
    )

    // Too soon and small change -> hold
    assertFalse(CurveEvaluator.shouldApplyUpdate(31.0, targetLevel = 9, state = state, nowEpochMs = 10_000L))

    // Held >= 30s, but PM2.5 moved < 3 ug/m3 -> hold
    assertFalse(CurveEvaluator.shouldApplyUpdate(32.0, targetLevel = 9, state = state, nowEpochMs = 35_000L))

    // Held >= 30s and moved >= 3 ug/m3 -> update
    assertTrue(CurveEvaluator.shouldApplyUpdate(33.5, targetLevel = 9, state = state, nowEpochMs = 35_000L))

    // Crossing >= 50 upward escalates immediately even within 30s
    assertTrue(CurveEvaluator.shouldApplyUpdate(50.5, targetLevel = 14, state = state, nowEpochMs = 5_000L))
  }

  @Test
  fun settings_roundTripSerialization() {
    val custom = AirQualityBands.balancedEpa()
    val raw = AirQualityBands.serializeSettings(custom)
    val parsed = AirQualityBands.deserializeSettings(raw)
    assertEquals(custom, parsed)
  }

  @Test
  fun ventilationAdvice_comparesIndoorVsOutdoorAqi() {
    assertEquals(VentilationAdvice.KEEP_CLOSED, CurveEvaluator.computeVentilationAdvice(roomPm25 = 20, outdoorAqi = 160))
    assertEquals(VentilationAdvice.SAFE_TO_OPEN, CurveEvaluator.computeVentilationAdvice(roomPm25 = 60, outdoorAqi = 45))
    assertEquals(VentilationAdvice.SIMILAR, CurveEvaluator.computeVentilationAdvice(roomPm25 = 20, outdoorAqi = 70))
  }

  @Test
  fun waqiAqiToPm25_matchesEpa2024Breakpoints() {
    assertEquals(0.0, CurveEvaluator.waqiAqiToPm25(0.0), 0.01)
    assertEquals(9.0, CurveEvaluator.waqiAqiToPm25(50.0), 0.01)
    assertEquals(35.4, CurveEvaluator.waqiAqiToPm25(100.0), 0.01)
    assertEquals(55.4, CurveEvaluator.waqiAqiToPm25(150.0), 0.01)
    assertEquals(122.5, CurveEvaluator.waqiAqiToPm25(198.0), 0.2)
    assertEquals(225.4, CurveEvaluator.waqiAqiToPm25(300.0), 0.01)
  }
}
