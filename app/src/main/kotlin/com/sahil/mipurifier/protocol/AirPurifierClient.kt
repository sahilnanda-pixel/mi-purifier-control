package com.sahil.mipurifier.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class PropertyWrite(
  val key: PurifierKey,
  val value: JsonPrimitive,
)

/**
 * High-level MIoT client for Xiaomi Mi Air Purifier 3 / 3H / 3C (and 4-series fallback).
 * Translates device properties cleanly through [PurifierProfiles].
 */
class AirPurifierClient(
  private val transport: MiioTransport,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val lastRealtimeWakeupByIp = mutableMapOf<String, Long>()

  suspend fun discoverDevices(timeoutMs: Int = 2200): List<DiscoveredDevice> =
    transport.discoverDevices(timeoutMs)

  suspend fun fetchDeviceInfo(ip: String, tokenHex: String): DeviceInfo {
    val result = transport.sendRpc(ip, tokenHex, method = "miIO.info")
    val obj = result as? JsonObject
      ?: throw MiioProtocolException("Unexpected miIO.info response: $result")
    return DeviceInfo(
      model = obj["model"]?.jsonPrimitive?.content,
      firmwareVersion = obj["fw_ver"]?.jsonPrimitive?.content,
      mac = obj["mac"]?.jsonPrimitive?.content,
    )
  }

  suspend fun fetchStatus(
    ip: String,
    tokenHex: String,
    profilePreference: ProfilePreference = ProfilePreference.AUTO,
    knownModelId: String? = null,
    knownFirmware: String? = null,
  ): PurifierStatus {
    var modelId = knownModelId
    var firmware = knownFirmware

    if (modelId == null && profilePreference == ProfilePreference.AUTO) {
      val info = fetchDeviceInfo(ip, tokenHex)
      modelId = info.model
      firmware = info.firmwareVersion
    }

    val spec = PurifierProfiles.forModel(modelId, profilePreference)

    // Mi Air Purifier 3H (mb3) suspends live PM2.5 sensor updates unless poked via siid=13, piid=9.
    val nowMs = clockMs()
    val lastWakeup = lastRealtimeWakeupByIp[ip]
    val needsWakeupPoke = lastWakeup == null || (nowMs - lastWakeup) >= REALTIME_WAKEUP_INTERVAL_MS
    if (needsWakeupPoke && (PurifierProfiles.needsRealtimeAqiWakeup(modelId) ||
      (modelId == null && spec.properties.containsKey(PurifierKey.AQI_REALTIME_UPDATE_DURATION)))
    ) {
      val wakeupAddr = spec.properties[PurifierKey.AQI_REALTIME_UPDATE_DURATION]
      if (wakeupAddr != null) {
        val ok = runCatching {
          val wakeupParams = buildJsonArray {
            add(
              buildJsonObject {
                put("did", PurifierKey.AQI_REALTIME_UPDATE_DURATION.wireName)
                put("siid", wakeupAddr.siid)
                put("piid", wakeupAddr.piid)
                put("value", 5)
              }
            )
          }
          transport.sendRpc(ip, tokenHex, method = "set_properties", params = wakeupParams)
        }.isSuccess
        if (ok) {
          lastRealtimeWakeupByIp[ip] = nowMs
        }
      }
    }

    val readableEntries = spec.properties.entries.filter { it.key.readable }
    val valuesByKey = mutableMapOf<PurifierKey, JsonPrimitive>()

    for (chunk in readableEntries.chunked(MAX_PROPERTIES_PER_PACKET)) {
      val params = buildJsonArray {
        for ((key, addr) in chunk) {
          add(
            buildJsonObject {
              put("did", key.wireName)
              put("siid", addr.siid)
              put("piid", addr.piid)
            }
          )
        }
      }
      val resultArray = transport.sendRpc(ip, tokenHex, method = "get_properties", params = params)
      parsePropertyResponses(resultArray, spec, valuesByKey)
    }

    val rawLedBrightness = valuesByKey[PurifierKey.LED_BRIGHTNESS]?.intOrNull
    return PurifierStatus(
      modelId = modelId,
      firmwareVersion = firmware,
      spec = spec,
      isOn = valuesByKey[PurifierKey.POWER]?.booleanOrNull ?: false,
      mode = PurifierMode.fromCode(valuesByKey[PurifierKey.MODE]?.intOrNull) ?: PurifierMode.AUTO,
      fanLevel = valuesByKey[PurifierKey.FAN_LEVEL]?.intOrNull,
      favoriteLevel = valuesByKey[PurifierKey.FAVORITE_LEVEL]?.intOrNull,
      favoriteRpm = valuesByKey[PurifierKey.FAVORITE_RPM]?.intOrNull,
      motorSpeedRpm = valuesByKey[PurifierKey.MOTOR_SPEED]?.intOrNull,
      pm25 = valuesByKey[PurifierKey.AQI]?.intOrNull,
      humidityPercent = valuesByKey[PurifierKey.HUMIDITY]?.intOrNull,
      temperatureC = valuesByKey[PurifierKey.TEMPERATURE]?.floatOrNull,
      filterLifePercent = valuesByKey[PurifierKey.FILTER_LIFE_REMAINING]?.intOrNull,
      filterHoursUsed = valuesByKey[PurifierKey.FILTER_HOURS_USED]?.intOrNull,
      buzzerOn = valuesByKey[PurifierKey.BUZZER]?.booleanOrNull,
      ledOn = valuesByKey[PurifierKey.LED]?.booleanOrNull,
      ledBrightness = LedBrightnessMode.fromRawValue(rawLedBrightness, spec.reversedLedBrightness),
      ledBrightnessLevel = valuesByKey[PurifierKey.LED_BRIGHTNESS_LEVEL]?.intOrNull,
      childLockOn = valuesByKey[PurifierKey.CHILD_LOCK]?.booleanOrNull,
      lastUpdatedEpochMs = clockMs(),
    )
  }

  suspend fun setPower(ip: String, tokenHex: String, spec: PurifierProfileSpec, on: Boolean) {
    setProperties(ip, tokenHex, spec, listOf(PropertyWrite(PurifierKey.POWER, JsonPrimitive(on))))
  }

  suspend fun setMode(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    mode: PurifierMode,
    ensurePowerOn: Boolean = false,
  ) {
    val writes = buildList {
      if (ensurePowerOn) add(PropertyWrite(PurifierKey.POWER, JsonPrimitive(true)))
      add(PropertyWrite(PurifierKey.MODE, JsonPrimitive(mode.code)))
    }
    setProperties(ip, tokenHex, spec, writes)
  }

  suspend fun setManualFanLevel(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    level: Int,
    ensurePowerOn: Boolean = false,
  ) {
    val clamped = level.coerceIn(1, 3)
    val writes = buildList {
      if (ensurePowerOn) add(PropertyWrite(PurifierKey.POWER, JsonPrimitive(true)))
      if (PurifierMode.FAN in spec.supportedModes) {
        add(PropertyWrite(PurifierKey.MODE, JsonPrimitive(PurifierMode.FAN.code)))
      }
      add(PropertyWrite(PurifierKey.FAN_LEVEL, JsonPrimitive(clamped)))
    }
    setProperties(ip, tokenHex, spec, writes)
  }

  suspend fun setFavoriteLevel(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    level: Int,
    ensurePowerOn: Boolean = false,
  ) {
    val clamped = level.coerceIn(spec.favoriteLevelRange)
    val writes = buildList {
      if (ensurePowerOn) add(PropertyWrite(PurifierKey.POWER, JsonPrimitive(true)))
      add(PropertyWrite(PurifierKey.MODE, JsonPrimitive(PurifierMode.FAVORITE.code)))
      add(PropertyWrite(PurifierKey.FAVORITE_LEVEL, JsonPrimitive(clamped)))
    }
    setProperties(ip, tokenHex, spec, writes)
  }

  suspend fun setFavoriteRpm(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    rpm: Int,
    ensurePowerOn: Boolean = false,
  ) {
    val snapped = ((rpm.coerceIn(spec.favoriteRpmRange) + 5) / 10) * 10
    val writes = buildList {
      if (ensurePowerOn) add(PropertyWrite(PurifierKey.POWER, JsonPrimitive(true)))
      add(PropertyWrite(PurifierKey.MODE, JsonPrimitive(PurifierMode.FAVORITE.code)))
      add(PropertyWrite(PurifierKey.FAVORITE_RPM, JsonPrimitive(snapped)))
    }
    setProperties(ip, tokenHex, spec, writes)
  }

  suspend fun setBuzzer(ip: String, tokenHex: String, spec: PurifierProfileSpec, on: Boolean) {
    setProperties(ip, tokenHex, spec, listOf(PropertyWrite(PurifierKey.BUZZER, JsonPrimitive(on))))
  }

  suspend fun setChildLock(ip: String, tokenHex: String, spec: PurifierProfileSpec, on: Boolean) {
    setProperties(ip, tokenHex, spec, listOf(PropertyWrite(PurifierKey.CHILD_LOCK, JsonPrimitive(on))))
  }

  suspend fun setLed(ip: String, tokenHex: String, spec: PurifierProfileSpec, on: Boolean) {
    setProperties(ip, tokenHex, spec, listOf(PropertyWrite(PurifierKey.LED, JsonPrimitive(on))))
  }

  suspend fun setLedBrightness(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    brightness: LedBrightnessMode,
  ) {
    val wireVal = if (spec.reversedLedBrightness) 2 - brightness.value else brightness.value
    setProperties(ip, tokenHex, spec, listOf(PropertyWrite(PurifierKey.LED_BRIGHTNESS, JsonPrimitive(wireVal))))
  }

  suspend fun setLedBrightnessLevel(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    level: Int,
  ) {
    setProperties(
      ip,
      tokenHex,
      spec,
      listOf(PropertyWrite(PurifierKey.LED_BRIGHTNESS_LEVEL, JsonPrimitive(level.coerceIn(0, 8)))),
    )
  }

  private suspend fun setProperties(
    ip: String,
    tokenHex: String,
    spec: PurifierProfileSpec,
    writes: List<PropertyWrite>,
  ) {
    val resolved = writes.mapNotNull { write ->
      val addr = spec.properties[write.key] ?: return@mapNotNull null
      Triple(write.key, addr, write.value)
    }
    if (resolved.isEmpty()) return

    val params = buildJsonArray {
      for ((key, addr, value) in resolved) {
        add(
          buildJsonObject {
            put("did", key.wireName)
            put("siid", addr.siid)
            put("piid", addr.piid)
            put("value", value)
          }
        )
      }
    }
    val response = transport.sendRpc(ip, tokenHex, method = "set_properties", params = params)
    verifySetResults(response)
  }

  private fun parsePropertyResponses(
    resultElement: JsonElement,
    spec: PurifierProfileSpec,
    out: MutableMap<PurifierKey, JsonPrimitive>,
  ) {
    val array = resultElement as? JsonArray ?: return
    val keyByAddress = spec.properties.entries.associate { (key, addr) ->
      (addr.siid to addr.piid) to key
    }
    for (item in array) {
      val obj = item.jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) continue
      val did = obj["did"]?.jsonPrimitive?.content
      val key = did?.let { d -> PurifierKey.entries.firstOrNull { it.wireName == d } }
        ?: run {
          val siid = obj["siid"]?.jsonPrimitive?.intOrNull
          val piid = obj["piid"]?.jsonPrimitive?.intOrNull
          if (siid != null && piid != null) keyByAddress[siid to piid] else null
        }
        ?: continue
      val value = obj["value"] as? JsonPrimitive ?: continue
      out[key] = value
    }
  }

  private fun verifySetResults(resultElement: JsonElement) {
    val array = resultElement as? JsonArray ?: return
    for (item in array) {
      val obj = item.jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: 0
      if (code != 0) {
        val did = obj["did"]?.jsonPrimitive?.content ?: "property"
        throw MiioDeviceException(code, "Failed to update $did")
      }
    }
  }

  companion object {
    private const val MAX_PROPERTIES_PER_PACKET = 12
    private const val REALTIME_WAKEUP_INTERVAL_MS = 60_000L
  }
}
