package com.sahil.mipurifier.protocol

/** Canonical MIoT property keys supported across Mi Air Purifier 3/3H/3C and 4-series models. */
enum class PurifierKey(val wireName: String, val readable: Boolean = true) {
  POWER("power"),
  FAN_LEVEL("fan_level"),
  MODE("mode"),
  AQI("aqi"),
  HUMIDITY("humidity"),
  TEMPERATURE("temperature"),
  FILTER_LIFE_REMAINING("filter_life_remaining"),
  FILTER_HOURS_USED("filter_hours_used"),
  BUZZER("buzzer"),
  LED("led"),
  LED_BRIGHTNESS("led_brightness"),
  LED_BRIGHTNESS_LEVEL("led_brightness_level"),
  CHILD_LOCK("child_lock"),
  FAVORITE_LEVEL("favorite_level"),
  FAVORITE_RPM("favorite_rpm"),
  MOTOR_SPEED("motor_speed"),
  AQI_REALTIME_UPDATE_DURATION("aqi_realtime_update_duration", readable = false),
}

data class MiotPropertyAddress(val siid: Int, val piid: Int)

enum class PurifierMode(val code: Int, val label: String) {
  AUTO(0, "Auto"),
  SLEEP(1, "Sleep"),
  FAVORITE(2, "Custom"),
  FAN(3, "Manual");

  companion object {
    fun fromCode(code: Int?): PurifierMode? = entries.firstOrNull { it.code == code }
  }
}

enum class LedBrightnessMode(val value: Int, val label: String) {
  BRIGHT(0, "Bright"),
  DIM(1, "Dim"),
  OFF(2, "Off");

  companion object {
    fun fromRawValue(raw: Int?, reversed: Boolean): LedBrightnessMode? {
      if (raw == null) return null
      val normalized = if (reversed) 2 - raw else raw
      return entries.firstOrNull { it.value == normalized }
    }
  }
}

enum class PurifierModelFamily(val label: String) {
  PURIFIER_3_3H("Mi Air Purifier 3 / 3H"),
  PURIFIER_3C("Mi Air Purifier 3C"),
  PURIFIER_4_SERIES("Mi Air Purifier 4 / 4 Pro"),
  PURIFIER_4_LITE("Mi Air Purifier 4 Lite"),
}

enum class ProfilePreference(val key: String, val label: String) {
  AUTO("auto", "Auto-detect (Recommended)"),
  PURIFIER_3_3H("mb3", "Mi Air Purifier 3 / 3H (mb3 / ma4)"),
  PURIFIER_3C("mb4", "Mi Air Purifier 3C (mb4)"),
  PURIFIER_4_SERIES("va2", "Mi Air Purifier 4 / 4 Pro"),
  PURIFIER_4_LITE("rma1", "Mi Air Purifier 4 Lite");

  companion object {
    fun fromKey(key: String?): ProfilePreference =
      entries.firstOrNull { it.key == key } ?: AUTO
  }
}

data class PurifierProfileSpec(
  val family: PurifierModelFamily,
  val properties: Map<PurifierKey, MiotPropertyAddress>,
  val supportedModes: List<PurifierMode>,
  val reversedLedBrightness: Boolean = false,
  val supportsFavoriteLevel: Boolean = false,
  val supportsFavoriteRpm: Boolean = true,
  val supportsFanLevels: Boolean = false,
  val favoriteLevelRange: IntRange = 0..14,
  val favoriteRpmRange: IntRange = 300..2200,
)

/**
 * Authoritative MIoT service/property mappings derived from python-miio's airpurifier_miot.py.
 * Supports Mi Air Purifier 3 (ma4), 3H (mb3/mb3a), 3C (mb4/mb4a), and 4-series fallback.
 */
object PurifierProfiles {

  private val spec3And3H = PurifierProfileSpec(
    family = PurifierModelFamily.PURIFIER_3_3H,
    properties = mapOf(
      PurifierKey.POWER to MiotPropertyAddress(2, 2),
      PurifierKey.FAN_LEVEL to MiotPropertyAddress(2, 4),
      PurifierKey.MODE to MiotPropertyAddress(2, 5),
      PurifierKey.AQI to MiotPropertyAddress(3, 6),
      PurifierKey.HUMIDITY to MiotPropertyAddress(3, 7),
      PurifierKey.TEMPERATURE to MiotPropertyAddress(3, 8),
      PurifierKey.FILTER_LIFE_REMAINING to MiotPropertyAddress(4, 3),
      PurifierKey.FILTER_HOURS_USED to MiotPropertyAddress(4, 5),
      PurifierKey.BUZZER to MiotPropertyAddress(5, 1),
      PurifierKey.LED_BRIGHTNESS to MiotPropertyAddress(6, 1),
      PurifierKey.LED to MiotPropertyAddress(6, 6),
      PurifierKey.CHILD_LOCK to MiotPropertyAddress(7, 1),
      PurifierKey.FAVORITE_RPM to MiotPropertyAddress(10, 7),
      PurifierKey.MOTOR_SPEED to MiotPropertyAddress(10, 8),
      PurifierKey.FAVORITE_LEVEL to MiotPropertyAddress(10, 10),
      PurifierKey.AQI_REALTIME_UPDATE_DURATION to MiotPropertyAddress(13, 9),
    ),
    supportedModes = listOf(PurifierMode.AUTO, PurifierMode.SLEEP, PurifierMode.FAN, PurifierMode.FAVORITE),
    supportsFavoriteLevel = true,
    supportsFavoriteRpm = true,
    supportsFanLevels = true,
  )

  private val spec3C = PurifierProfileSpec(
    family = PurifierModelFamily.PURIFIER_3C,
    properties = mapOf(
      PurifierKey.POWER to MiotPropertyAddress(2, 1),
      PurifierKey.MODE to MiotPropertyAddress(2, 4),
      PurifierKey.AQI to MiotPropertyAddress(3, 4),
      PurifierKey.FILTER_LIFE_REMAINING to MiotPropertyAddress(4, 1),
      PurifierKey.FILTER_HOURS_USED to MiotPropertyAddress(4, 3),
      PurifierKey.BUZZER to MiotPropertyAddress(6, 1),
      PurifierKey.LED_BRIGHTNESS_LEVEL to MiotPropertyAddress(7, 2),
      PurifierKey.CHILD_LOCK to MiotPropertyAddress(8, 1),
      PurifierKey.MOTOR_SPEED to MiotPropertyAddress(9, 1),
      PurifierKey.FAVORITE_RPM to MiotPropertyAddress(9, 3),
    ),
    supportedModes = listOf(PurifierMode.AUTO, PurifierMode.SLEEP, PurifierMode.FAVORITE),
    supportsFavoriteLevel = false,
    supportsFavoriteRpm = true,
    supportsFanLevels = false,
  )

  private val spec4Series = PurifierProfileSpec(
    family = PurifierModelFamily.PURIFIER_4_SERIES,
    properties = mapOf(
      PurifierKey.POWER to MiotPropertyAddress(2, 1),
      PurifierKey.MODE to MiotPropertyAddress(2, 4),
      PurifierKey.FAN_LEVEL to MiotPropertyAddress(2, 5),
      PurifierKey.HUMIDITY to MiotPropertyAddress(3, 1),
      PurifierKey.AQI to MiotPropertyAddress(3, 4),
      PurifierKey.TEMPERATURE to MiotPropertyAddress(3, 7),
      PurifierKey.FILTER_LIFE_REMAINING to MiotPropertyAddress(4, 1),
      PurifierKey.FILTER_HOURS_USED to MiotPropertyAddress(4, 3),
      PurifierKey.BUZZER to MiotPropertyAddress(6, 1),
      PurifierKey.CHILD_LOCK to MiotPropertyAddress(8, 1),
      PurifierKey.MOTOR_SPEED to MiotPropertyAddress(9, 1),
      PurifierKey.FAVORITE_RPM to MiotPropertyAddress(9, 3),
      PurifierKey.FAVORITE_LEVEL to MiotPropertyAddress(9, 5),
      PurifierKey.AQI_REALTIME_UPDATE_DURATION to MiotPropertyAddress(11, 4),
      PurifierKey.LED_BRIGHTNESS to MiotPropertyAddress(13, 2),
    ),
    supportedModes = listOf(PurifierMode.AUTO, PurifierMode.SLEEP, PurifierMode.FAN, PurifierMode.FAVORITE),
    reversedLedBrightness = true,
    supportsFavoriteLevel = true,
    supportsFavoriteRpm = true,
    supportsFanLevels = true,
  )

  private val spec4LiteRma1 = PurifierProfileSpec(
    family = PurifierModelFamily.PURIFIER_4_LITE,
    properties = mapOf(
      PurifierKey.POWER to MiotPropertyAddress(2, 1),
      PurifierKey.MODE to MiotPropertyAddress(2, 4),
      PurifierKey.HUMIDITY to MiotPropertyAddress(3, 1),
      PurifierKey.AQI to MiotPropertyAddress(3, 4),
      PurifierKey.TEMPERATURE to MiotPropertyAddress(3, 7),
      PurifierKey.FILTER_LIFE_REMAINING to MiotPropertyAddress(4, 1),
      PurifierKey.FILTER_HOURS_USED to MiotPropertyAddress(4, 3),
      PurifierKey.BUZZER to MiotPropertyAddress(6, 1),
      PurifierKey.CHILD_LOCK to MiotPropertyAddress(8, 1),
      PurifierKey.MOTOR_SPEED to MiotPropertyAddress(9, 1),
      PurifierKey.FAVORITE_LEVEL to MiotPropertyAddress(9, 2),
      PurifierKey.AQI_REALTIME_UPDATE_DURATION to MiotPropertyAddress(11, 4),
      PurifierKey.LED_BRIGHTNESS to MiotPropertyAddress(13, 2),
    ),
    supportedModes = listOf(PurifierMode.AUTO, PurifierMode.SLEEP, PurifierMode.FAVORITE),
    supportsFavoriteLevel = true,
    supportsFavoriteRpm = false,
    supportsFanLevels = false,
  )

  private val spec4LiteRmb1 = spec4LiteRma1.copy(
    properties = spec4LiteRma1.properties + (PurifierKey.FAVORITE_LEVEL to MiotPropertyAddress(9, 11)),
    reversedLedBrightness = true,
  )

  private val modelSpecs: Map<String, PurifierProfileSpec> = mapOf(
    "zhimi.airpurifier.ma4" to spec3And3H,
    "zhimi.airpurifier.mb3" to spec3And3H,
    "zhimi.airpurifier.mb3a" to spec3And3H,
    "zhimi.airp.mb3a" to spec3And3H,
    "zhimi.airpurifier.va1" to spec3And3H,
    "zhimi.airpurifier.vb2" to spec3And3H,
    "zhimi.airpurifier.mb4" to spec3C,
    "zhimi.airp.mb4a" to spec3C,
    "zhimi.airp.mb5" to spec4Series,
    "zhimi.airp.mb5a" to spec4Series,
    "zhimi.airp.va2" to spec4Series,
    "zhimi.airp.vb4" to spec4Series,
    "zhimi.airpurifier.rma1" to spec4LiteRma1,
    "zhimi.airp.rmb1" to spec4LiteRmb1,
  )

  fun forModel(modelId: String?, preference: ProfilePreference = ProfilePreference.AUTO): PurifierProfileSpec {
    if (preference != ProfilePreference.AUTO) {
      return when (preference) {
        ProfilePreference.PURIFIER_3_3H -> spec3And3H
        ProfilePreference.PURIFIER_3C -> spec3C
        ProfilePreference.PURIFIER_4_SERIES -> spec4Series
        ProfilePreference.PURIFIER_4_LITE -> spec4LiteRma1
        ProfilePreference.AUTO -> spec3And3H
      }
    }
    return modelSpecs[modelId?.lowercase()] ?: spec3And3H
  }

  fun needsRealtimeAqiWakeup(modelId: String?): Boolean =
    modelId?.lowercase() in setOf("zhimi.airpurifier.mb3", "zhimi.airpurifier.mb3a", "zhimi.airp.mb3a")

  fun friendlyModelName(modelId: String?): String = when (modelId?.lowercase()) {
    "zhimi.airpurifier.ma4" -> "Mi Air Purifier 3"
    "zhimi.airpurifier.mb3", "zhimi.airpurifier.mb3a", "zhimi.airp.mb3a" -> "Mi Air Purifier 3H"
    "zhimi.airpurifier.mb4", "zhimi.airp.mb4a" -> "Mi Air Purifier 3C"
    "zhimi.airp.mb5", "zhimi.airp.mb5a" -> "Mi Air Purifier 4"
    "zhimi.airp.va2", "zhimi.airp.vb4" -> "Mi Air Purifier 4 Pro"
    "zhimi.airpurifier.rma1", "zhimi.airpurifier.rma2", "zhimi.airp.rmb1" -> "Mi Air Purifier 4 Lite"
    null, "" -> "Mi Air Purifier 3"
    else -> modelId
  }
}

data class PurifierStatus(
  val modelId: String?,
  val firmwareVersion: String?,
  val spec: PurifierProfileSpec,
  val isOn: Boolean,
  val mode: PurifierMode,
  val fanLevel: Int?,
  val favoriteLevel: Int?,
  val favoriteRpm: Int?,
  val motorSpeedRpm: Int?,
  val pm25: Int?,
  val humidityPercent: Int?,
  val temperatureC: Float?,
  val filterLifePercent: Int?,
  val filterHoursUsed: Int?,
  val buzzerOn: Boolean?,
  val ledOn: Boolean?,
  val ledBrightness: LedBrightnessMode?,
  val ledBrightnessLevel: Int?,
  val childLockOn: Boolean?,
  val lastUpdatedEpochMs: Long,
)

data class DiscoveredDevice(
  val ip: String,
  val deviceIdHex: String,
  val tokenHexIfExposed: String?,
)

data class DeviceInfo(
  val model: String?,
  val firmwareVersion: String?,
  val mac: String?,
)
