package com.sahil.mipurifier.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.sahil.mipurifier.protocol.AirPurifierClient
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.CurveBandSetting
import com.sahil.mipurifier.protocol.CurveDecisionState
import com.sahil.mipurifier.protocol.CurveEvaluation
import com.sahil.mipurifier.protocol.CurveEvaluator
import com.sahil.mipurifier.protocol.DeviceInfo
import com.sahil.mipurifier.protocol.DiscoveredDevice
import com.sahil.mipurifier.protocol.LedBrightnessMode
import com.sahil.mipurifier.protocol.MiioDeviceException
import com.sahil.mipurifier.protocol.MiioInvalidTokenException
import com.sahil.mipurifier.protocol.ProfilePreference
import com.sahil.mipurifier.protocol.PurifierMode
import com.sahil.mipurifier.protocol.PurifierProfileSpec
import com.sahil.mipurifier.protocol.PurifierProfiles
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.protocol.TransportRoute
import com.sahil.mipurifier.protocol.XiaomiCloudAuthExpiredException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PurifierConfig(
  val ip: String = "",
  val token: String = "",
  val nickname: String = "Mi Air Purifier 3",
  val profilePreference: ProfilePreference = ProfilePreference.AUTO,
  val detectedModelId: String? = null,
  val detectedFirmware: String? = null,
  val cloudDeviceId: String = "",
  val cloudRegion: String = "",
  val cloudEnabled: Boolean = true,
  val smartAutoEnabled: Boolean = true,
  val smartAutoBackgroundOnWifi: Boolean = true,
  val smartAutoAllowCloud: Boolean = false,
  val curveBands: List<CurveBandSetting> = AirQualityBands.defaultKeepUnder50(),
  val latitude: Double? = null,
  val longitude: Double? = null,
  val locationLabel: String = "",
  val waqiToken: String = "",
) {
  val hasLocalCredentials: Boolean
    get() = ip.isNotBlank() && token.length == 32

  val hasCloudDevice: Boolean
    get() = cloudEnabled && cloudDeviceId.isNotBlank() && cloudRegion.isNotBlank()

  val isConfigured: Boolean
    get() = hasLocalCredentials || hasCloudDevice

  val hasLocation: Boolean
    get() = latitude != null && longitude != null
}

interface PurifierConfigStore {
  fun load(): PurifierConfig
  fun save(config: PurifierConfig)
  fun loadCachedStatus(profilePreference: ProfilePreference): PurifierStatus? = null
  fun saveCachedStatus(status: PurifierStatus?) = Unit
  fun loadCachedOutdoorAqi(): OutdoorAqiReading? = null
  fun saveCachedOutdoorAqi(reading: OutdoorAqiReading?) = Unit
}

interface SmartAutoController {
  fun startService()
  fun stopService()
  fun isOnWifi(): Boolean
  fun canUseCloud(): Boolean = false
  fun activeTransportRoute(): TransportRoute = TransportRoute.NONE
  fun onStatusChanged(status: PurifierStatus?)
  fun onOutdoorAqiChanged(status: PurifierStatus?, outdoorAqi: OutdoorAqiReading?) = Unit
}

object NoOpSmartAutoController : SmartAutoController {
  override fun startService() = Unit
  override fun stopService() = Unit
  override fun isOnWifi(): Boolean = true
  override fun onStatusChanged(status: PurifierStatus?) = Unit
}

class SharedPreferencesPurifierConfigStore(context: Context) : PurifierConfigStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun load(): PurifierConfig {
    val latStr = prefs.getString(KEY_LATITUDE, null)
    val lonStr = prefs.getString(KEY_LONGITUDE, null)
    val smartAuto = if (!prefs.contains(KEY_DEFAULT_SMART_AUTO_V2)) {
      prefs.edit {
        putBoolean(KEY_DEFAULT_SMART_AUTO_V2, true)
        putBoolean(KEY_SMART_AUTO, true)
      }
      true
    } else {
      prefs.getBoolean(KEY_SMART_AUTO, true)
    }
    return PurifierConfig(
      ip = prefs.getString(KEY_IP, "").orEmpty(),
      token = prefs.getString(KEY_TOKEN, "").orEmpty(),
      nickname = prefs.getString(KEY_NICKNAME, "Mi Air Purifier 3").orEmpty()
        .ifBlank { "Mi Air Purifier 3" },
      profilePreference = ProfilePreference.fromKey(prefs.getString(KEY_PROFILE, null)),
      detectedModelId = prefs.getString(KEY_MODEL_ID, null),
      detectedFirmware = prefs.getString(KEY_FIRMWARE, null),
      cloudDeviceId = prefs.getString(KEY_CLOUD_DID, "").orEmpty(),
      cloudRegion = prefs.getString(KEY_CLOUD_REGION, "").orEmpty(),
      cloudEnabled = prefs.getBoolean(KEY_CLOUD_ENABLED, true),
      smartAutoEnabled = smartAuto,
      smartAutoBackgroundOnWifi = prefs.getBoolean(KEY_SMART_AUTO_BG, true),
      smartAutoAllowCloud = prefs.getBoolean(KEY_SMART_AUTO_CLOUD, false),
      curveBands = AirQualityBands.deserializeSettings(prefs.getString(KEY_CURVE_BANDS, null)),
      latitude = latStr?.toDoubleOrNull(),
      longitude = lonStr?.toDoubleOrNull(),
      locationLabel = prefs.getString(KEY_LOCATION_LABEL, "").orEmpty(),
      waqiToken = prefs.getString(KEY_WAQI_TOKEN, "").orEmpty(),
    )
  }

  override fun save(config: PurifierConfig) {
    prefs.edit {
      putString(KEY_IP, config.ip.trim())
      putString(KEY_TOKEN, config.token.trim().lowercase())
      putString(KEY_NICKNAME, config.nickname.trim().ifBlank { "Mi Air Purifier 3" })
      putString(KEY_PROFILE, config.profilePreference.key)
      putString(KEY_MODEL_ID, config.detectedModelId)
      putString(KEY_FIRMWARE, config.detectedFirmware)
      putString(KEY_CLOUD_DID, config.cloudDeviceId.trim())
      putString(KEY_CLOUD_REGION, config.cloudRegion.trim().lowercase())
      putBoolean(KEY_CLOUD_ENABLED, config.cloudEnabled)
      putBoolean(KEY_SMART_AUTO, config.smartAutoEnabled)
      putBoolean(KEY_SMART_AUTO_BG, config.smartAutoBackgroundOnWifi)
      putBoolean(KEY_SMART_AUTO_CLOUD, config.smartAutoAllowCloud)
      putString(KEY_CURVE_BANDS, AirQualityBands.serializeSettings(config.curveBands))
      if (config.latitude != null && config.longitude != null) {
        putString(KEY_LATITUDE, config.latitude.toString())
        putString(KEY_LONGITUDE, config.longitude.toString())
      } else {
        remove(KEY_LATITUDE)
        remove(KEY_LONGITUDE)
      }
      putString(KEY_LOCATION_LABEL, config.locationLabel.trim())
      putString(KEY_WAQI_TOKEN, config.waqiToken.trim())
    }
  }

  override fun loadCachedStatus(profilePreference: ProfilePreference): PurifierStatus? {
    val raw = prefs.getString(KEY_CACHED_STATUS, null) ?: return null
    val snap = runCatching { snapshotJson.decodeFromString<CachedStatusSnapshot>(raw) }.getOrNull() ?: return null
    return PurifierStatus(
      modelId = snap.modelId,
      firmwareVersion = snap.firmwareVersion,
      spec = PurifierProfiles.forModel(snap.modelId, profilePreference),
      isOn = snap.isOn,
      mode = PurifierMode.entries.firstOrNull { it.code == snap.modeCode } ?: PurifierMode.AUTO,
      fanLevel = snap.fanLevel,
      favoriteLevel = snap.favoriteLevel,
      favoriteRpm = snap.favoriteRpm,
      motorSpeedRpm = snap.motorSpeedRpm,
      pm25 = snap.pm25,
      humidityPercent = snap.humidityPercent,
      temperatureC = snap.temperatureC,
      filterLifePercent = snap.filterLifePercent,
      filterHoursUsed = snap.filterHoursUsed,
      buzzerOn = snap.buzzerOn,
      ledOn = snap.ledOn,
      ledBrightness = snap.ledBrightnessValue?.let { v -> LedBrightnessMode.entries.firstOrNull { it.value == v } },
      ledBrightnessLevel = snap.ledBrightnessLevel,
      childLockOn = snap.childLockOn,
      lastUpdatedEpochMs = snap.lastUpdatedEpochMs,
    )
  }

  override fun saveCachedStatus(status: PurifierStatus?) {
    prefs.edit {
      if (status == null) {
        remove(KEY_CACHED_STATUS)
      } else {
        val snap = CachedStatusSnapshot(
          modelId = status.modelId,
          firmwareVersion = status.firmwareVersion,
          isOn = status.isOn,
          modeCode = status.mode.code,
          fanLevel = status.fanLevel,
          favoriteLevel = status.favoriteLevel,
          favoriteRpm = status.favoriteRpm,
          motorSpeedRpm = status.motorSpeedRpm,
          pm25 = status.pm25,
          humidityPercent = status.humidityPercent,
          temperatureC = status.temperatureC,
          filterLifePercent = status.filterLifePercent,
          filterHoursUsed = status.filterHoursUsed,
          buzzerOn = status.buzzerOn,
          ledOn = status.ledOn,
          ledBrightnessValue = status.ledBrightness?.value,
          ledBrightnessLevel = status.ledBrightnessLevel,
          childLockOn = status.childLockOn,
          lastUpdatedEpochMs = status.lastUpdatedEpochMs,
        )
        putString(KEY_CACHED_STATUS, snapshotJson.encodeToString(CachedStatusSnapshot.serializer(), snap))
      }
    }
  }

  override fun loadCachedOutdoorAqi(): OutdoorAqiReading? {
    val raw = prefs.getString(KEY_CACHED_OUTDOOR, null) ?: return null
    val snap = runCatching { snapshotJson.decodeFromString<CachedOutdoorAqiSnapshot>(raw) }.getOrNull() ?: return null
    return OutdoorAqiReading(
      aqi = snap.aqi,
      stationName = snap.stationName,
      distanceKm = snap.distanceKm,
      isPhysicalStation = snap.isPhysicalStation,
      outdoorPm25 = snap.outdoorPm25,
      observedAt = snap.observedAt,
      fetchedAtEpochMs = snap.fetchedAtEpochMs,
    )
  }

  override fun saveCachedOutdoorAqi(reading: OutdoorAqiReading?) {
    prefs.edit {
      if (reading == null) {
        remove(KEY_CACHED_OUTDOOR)
      } else {
        val snap = CachedOutdoorAqiSnapshot(
          aqi = reading.aqi,
          stationName = reading.stationName,
          distanceKm = reading.distanceKm,
          isPhysicalStation = reading.isPhysicalStation,
          outdoorPm25 = reading.outdoorPm25,
          observedAt = reading.observedAt,
          fetchedAtEpochMs = reading.fetchedAtEpochMs,
        )
        putString(KEY_CACHED_OUTDOOR, snapshotJson.encodeToString(CachedOutdoorAqiSnapshot.serializer(), snap))
      }
    }
  }

  @Serializable
  private data class CachedStatusSnapshot(
    val modelId: String? = null,
    val firmwareVersion: String? = null,
    val isOn: Boolean,
    val modeCode: Int,
    val fanLevel: Int? = null,
    val favoriteLevel: Int? = null,
    val favoriteRpm: Int? = null,
    val motorSpeedRpm: Int? = null,
    val pm25: Int? = null,
    val humidityPercent: Int? = null,
    val temperatureC: Float? = null,
    val filterLifePercent: Int? = null,
    val filterHoursUsed: Int? = null,
    val buzzerOn: Boolean? = null,
    val ledOn: Boolean? = null,
    val ledBrightnessValue: Int? = null,
    val ledBrightnessLevel: Int? = null,
    val childLockOn: Boolean? = null,
    val lastUpdatedEpochMs: Long,
  )

  @Serializable
  private data class CachedOutdoorAqiSnapshot(
    val aqi: Int,
    val stationName: String,
    val distanceKm: Double? = null,
    val isPhysicalStation: Boolean,
    val outdoorPm25: Double? = null,
    val observedAt: String? = null,
    val fetchedAtEpochMs: Long,
  )

  private companion object {
    val snapshotJson = Json { ignoreUnknownKeys = true }
    const val PREFS_NAME = "mi_purifier_config"
    const val KEY_IP = "ip"
    const val KEY_TOKEN = "token"
    const val KEY_NICKNAME = "nickname"
    const val KEY_PROFILE = "profile"
    const val KEY_MODEL_ID = "detected_model_id"
    const val KEY_FIRMWARE = "detected_firmware"
    const val KEY_CLOUD_DID = "cloud_device_id"
    const val KEY_CLOUD_REGION = "cloud_region"
    const val KEY_CLOUD_ENABLED = "cloud_enabled"
    const val KEY_SMART_AUTO = "smart_auto_enabled"
    const val KEY_DEFAULT_SMART_AUTO_V2 = "smart_auto_default_v2"
    const val KEY_SMART_AUTO_BG = "smart_auto_bg"
    const val KEY_SMART_AUTO_CLOUD = "smart_auto_allow_cloud"
    const val KEY_CURVE_BANDS = "curve_bands"
    const val KEY_LATITUDE = "latitude"
    const val KEY_LONGITUDE = "longitude"
    const val KEY_LOCATION_LABEL = "location_label"
    const val KEY_WAQI_TOKEN = "waqi_token"
    const val KEY_CACHED_STATUS = "cached_status_json"
    const val KEY_CACHED_OUTDOOR = "cached_outdoor_json"
  }
}

sealed interface ConnectionStatus {
  data object Unconfigured : ConnectionStatus
  data object Connecting : ConnectionStatus
  data object Connected : ConnectionStatus
  data class Error(val message: String) : ConnectionStatus
}

data class PurifierRepoState(
  val config: PurifierConfig,
  val status: PurifierStatus? = null,
  val connectionStatus: ConnectionStatus =
    if (config.isConfigured) ConnectionStatus.Connecting else ConnectionStatus.Unconfigured,
  val isBusy: Boolean = false,
  val isRefreshing: Boolean = false,
  val isOnWifi: Boolean = true,
  val transportRoute: TransportRoute = TransportRoute.NONE,
  val actionError: String? = null,
  val outdoorAqi: OutdoorAqiReading? = null,
  val isLoadingOutdoorAqi: Boolean = false,
  val outdoorAqiError: String? = null,
  val smartAutoEvaluation: CurveEvaluation? = null,
)

/**
 * Single source of truth for purifier state, Smart (<50) curve execution, and nearest station AQI.
 */
class PurifierRepository(
  private val client: AirPurifierClient,
  private val configStore: PurifierConfigStore,
  private val outdoorClient: OutdoorAqiDataSource? = null,
  private val smartAutoController: SmartAutoController = NoOpSmartAutoController,
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
  private val pollIntervalMs: Long = 4_000L,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val initialConfig = configStore.load()
  private val initialStatus = if (initialConfig.isConfigured) {
    configStore.loadCachedStatus(initialConfig.profilePreference)
  } else {
    null
  }
  private val initialOutdoor = if (initialConfig.hasLocation) {
    configStore.loadCachedOutdoorAqi()
  } else {
    null
  }
  private val initialEvaluation = initialStatus?.pm25?.let {
    CurveEvaluator.evaluate(it.toDouble(), initialConfig.curveBands)
  }
  private val _state = MutableStateFlow(
    PurifierRepoState(
      config = initialConfig,
      status = initialStatus,
      connectionStatus = when {
        !initialConfig.isConfigured -> ConnectionStatus.Unconfigured
        initialStatus != null -> ConnectionStatus.Connected
        else -> ConnectionStatus.Connecting
      },
      outdoorAqi = initialOutdoor,
      smartAutoEvaluation = initialEvaluation,
    )
  )
  val state: StateFlow<PurifierRepoState> = _state.asStateFlow()

  private var pollingJob: Job? = null
  private var decisionState = CurveDecisionState()
  private var consecutivePollFailures: Int = 0

  private fun shouldRunBackgroundService(cfg: PurifierConfig): Boolean {
    if (!cfg.isConfigured || !cfg.smartAutoEnabled || !cfg.smartAutoBackgroundOnWifi) return false
    if (_state.value.status?.isOn == false) return false
    if (smartAutoController.isOnWifi() && cfg.hasLocalCredentials) return true
    return cfg.smartAutoAllowCloud && cfg.hasCloudDevice && smartAutoController.canUseCloud()
  }

  private fun canReachPurifier(cfg: PurifierConfig, onWifi: Boolean): Boolean {
    val canLocal = onWifi && cfg.hasLocalCredentials
    val canCloud = cfg.hasCloudDevice && smartAutoController.canUseCloud()
    return canLocal || canCloud
  }

  fun startPolling() {
    val cfg = _state.value.config
    if (shouldRunBackgroundService(cfg)) {
      smartAutoController.startService()
    }
    if (pollingJob?.isActive == true) return
    pollingJob = scope.launch {
      while (isActive) {
        val currentConfig = _state.value.config
        if (currentConfig.isConfigured) {
          refreshOnce(showSpinner = false)
        } else {
          _state.update { it.copy(connectionStatus = ConnectionStatus.Unconfigured) }
        }
        if (currentConfig.hasLocation) {
          val existing = _state.value.outdoorAqi
          val stale = existing == null || (clockMs() - existing.fetchedAtEpochMs) >= OUTDOOR_REFRESH_MS
          if (stale && !_state.value.isLoadingOutdoorAqi) {
            refreshOutdoorAqi(force = false)
          }
        }
        delay(pollIntervalMs)
      }
    }
  }

  fun stopPolling() {
    pollingJob?.cancel()
    pollingJob = null
  }

  suspend fun refreshOnce(showSpinner: Boolean = true) {
    val config = _state.value.config
    if (!config.isConfigured) {
      consecutivePollFailures = 0
      _state.update { it.copy(connectionStatus = ConnectionStatus.Unconfigured, isRefreshing = false) }
      return
    }
    var onWifi = smartAutoController.isOnWifi()
    if (!onWifi && _state.value.status != null && !showSpinner && !canReachPurifier(config, onWifi = false)) {
      delay(250)
      onWifi = smartAutoController.isOnWifi()
    }
    if (!canReachPurifier(config, onWifi)) {
      val msg = when {
        config.hasCloudDevice && !smartAutoController.canUseCloud() ->
          "Xiaomi Cloud session needed — sign in in Settings or switch to home Wi-Fi"
        !onWifi ->
          "Switch to home Wi-Fi or sign in to Xiaomi Cloud for remote control"
        else ->
          "Enter purifier IP & token or link a Xiaomi Cloud device in Settings"
      }
      _state.update {
        it.copy(
          isOnWifi = onWifi,
          transportRoute = TransportRoute.NONE,
          isRefreshing = false,
          connectionStatus = ConnectionStatus.Error(msg),
        )
      }
      return
    }

    _state.update {
      it.copy(
        isOnWifi = onWifi,
        isRefreshing = showSpinner,
        connectionStatus = if (it.status == null) ConnectionStatus.Connecting else it.connectionStatus,
      )
    }

    var attempt = 0
    while (attempt < 2) {
      try {
        var status = client.fetchStatus(
          ip = config.ip,
          tokenHex = config.token,
          profilePreference = config.profilePreference,
          knownModelId = config.detectedModelId,
          knownFirmware = config.detectedFirmware,
        )
        val updatedConfig = if (
          status.modelId != config.detectedModelId || status.firmwareVersion != config.detectedFirmware
        ) {
          config.copy(
            detectedModelId = status.modelId,
            detectedFirmware = status.firmwareVersion,
          ).also { configStore.save(it) }
        } else {
          config
        }

        val evaluation = status.pm25?.let { pm ->
          CurveEvaluator.evaluate(pm.toDouble(), updatedConfig.curveBands)
        }

        if (updatedConfig.smartAutoEnabled && status.isOn && status.pm25 != null && evaluation != null) {
          status = applySmartAutoCurveIfNeeded(updatedConfig, status, evaluation, allowPowerOn = false)
        }

        consecutivePollFailures = 0
        configStore.saveCachedStatus(status)
        val route = smartAutoController.activeTransportRoute().let { detected ->
          if (detected != TransportRoute.NONE) detected
          else if (onWifi && updatedConfig.hasLocalCredentials) TransportRoute.LOCAL_WIFI
          else TransportRoute.XIAOMI_CLOUD
        }
        _state.update {
          it.copy(
            config = updatedConfig,
            status = status,
            connectionStatus = ConnectionStatus.Connected,
            transportRoute = route,
            isRefreshing = false,
            actionError = null,
            smartAutoEvaluation = evaluation,
          )
        }
        smartAutoController.onStatusChanged(status)
        return
      } catch (ce: CancellationException) {
        throw ce
      } catch (ex: Exception) {
        val unrecoverable = ex is MiioInvalidTokenException ||
          ex is MiioDeviceException ||
          ex is XiaomiCloudAuthExpiredException
        if (!unrecoverable && _state.value.status != null && attempt == 0) {
          attempt++
          delay(250)
          continue
        }
        consecutivePollFailures++
        _state.update {
          val shouldSurfaceError = unrecoverable || it.status == null || consecutivePollFailures >= 2
          it.copy(
            transportRoute = if (shouldSurfaceError) TransportRoute.NONE else it.transportRoute,
            connectionStatus = if (shouldSurfaceError) {
              ConnectionStatus.Error(ex.message ?: "Unable to reach purifier")
            } else {
              it.connectionStatus
            },
            isRefreshing = false,
          )
        }
        return
      }
    }
  }

  private suspend fun applySmartAutoCurveIfNeeded(
    config: PurifierConfig,
    status: PurifierStatus,
    evaluation: CurveEvaluation,
    allowPowerOn: Boolean = false,
  ): PurifierStatus {
    if (!status.isOn && !allowPowerOn) return status
    val pm = status.pm25?.toDouble() ?: return status
    val nowMs = clockMs()
    val mustTakeOverMode = (!status.isOn && allowPowerOn) || status.mode != PurifierMode.FAVORITE
    if (decisionState.lastAppliedLevel == null && !mustTakeOverMode) {
      val alreadySynced = if (status.spec.supportsFavoriteLevel) {
        status.favoriteLevel == evaluation.targetLevel
      } else {
        status.favoriteRpm == evaluation.targetRpm
      }
      if (alreadySynced) {
        decisionState = CurveDecisionState(
          lastAppliedLevel = evaluation.targetLevel,
          lastAppliedPm25 = pm,
          lastChangeEpochMs = nowMs,
        )
        return status
      }
    }
    val shouldUpdateSpeed = CurveEvaluator.shouldApplyUpdate(pm, evaluation.targetLevel, decisionState, nowMs)
    val hardwareMismatch = if (status.spec.supportsFavoriteLevel) {
      status.favoriteLevel != evaluation.targetLevel && shouldUpdateSpeed
    } else {
      status.favoriteRpm != evaluation.targetRpm && shouldUpdateSpeed
    }

    if (!mustTakeOverMode && !hardwareMismatch && !shouldUpdateSpeed) {
      return status
    }

    if (status.spec.supportsFavoriteLevel) {
      client.setFavoriteLevel(
        ip = config.ip,
        tokenHex = config.token,
        spec = status.spec,
        level = evaluation.targetLevel,
        ensurePowerOn = !status.isOn && allowPowerOn,
      )
      decisionState = CurveDecisionState(
        lastAppliedLevel = evaluation.targetLevel,
        lastAppliedPm25 = pm,
        lastChangeEpochMs = nowMs,
      )
      return status.copy(
        isOn = true,
        mode = PurifierMode.FAVORITE,
        favoriteLevel = evaluation.targetLevel,
      )
    }

    if (status.spec.supportsFavoriteRpm) {
      client.setFavoriteRpm(
        ip = config.ip,
        tokenHex = config.token,
        spec = status.spec,
        rpm = evaluation.targetRpm,
        ensurePowerOn = !status.isOn && allowPowerOn,
      )
      decisionState = CurveDecisionState(
        lastAppliedLevel = evaluation.targetLevel,
        lastAppliedPm25 = pm,
        lastChangeEpochMs = nowMs,
      )
      return status.copy(
        isOn = true,
        mode = PurifierMode.FAVORITE,
        favoriteRpm = evaluation.targetRpm,
      )
    }
    return status
  }

  suspend fun refreshOutdoorAqi(force: Boolean = true) {
    val ds = outdoorClient ?: return
    val cfg = _state.value.config
    val lat = cfg.latitude ?: return
    val lon = cfg.longitude ?: return

    if (!force && _state.value.isLoadingOutdoorAqi) return
    _state.update { it.copy(isLoadingOutdoorAqi = true, outdoorAqiError = null) }
    try {
      val reading = ds.fetchNearestStation(
        latitude = lat,
        longitude = lon,
        locationLabel = cfg.locationLabel,
        waqiToken = cfg.waqiToken,
      )
      configStore.saveCachedOutdoorAqi(reading)
      _state.update {
        it.copy(
          outdoorAqi = reading,
          isLoadingOutdoorAqi = false,
          outdoorAqiError = null,
        )
      }
      smartAutoController.onOutdoorAqiChanged(_state.value.status, reading)
    } catch (ce: CancellationException) {
      throw ce
    } catch (ex: Exception) {
      _state.update {
        it.copy(
          isLoadingOutdoorAqi = false,
          outdoorAqiError = ex.message ?: "Unable to fetch outdoor AQI",
        )
      }
    }
  }

  suspend fun searchCities(query: String): Result<List<CitySearchResult>> = runCatching {
    val ds = outdoorClient ?: throw IllegalStateException("Outdoor client unavailable")
    ds.searchCities(query)
  }

  suspend fun testAndSaveOutdoorStation(
    latitude: Double,
    longitude: Double,
    locationLabel: String,
    waqiToken: String,
  ): Result<OutdoorAqiReading> = runCatching {
    val ds = outdoorClient ?: throw IllegalStateException("Outdoor client unavailable")
    val reading = ds.fetchNearestStation(latitude, longitude, locationLabel, waqiToken)
    val updated = _state.value.config.copy(
      latitude = latitude,
      longitude = longitude,
      locationLabel = locationLabel.trim(),
      waqiToken = waqiToken.trim(),
    )
    configStore.save(updated)
    configStore.saveCachedOutdoorAqi(reading)
    _state.update {
      it.copy(
        config = updated,
        outdoorAqi = reading,
        outdoorAqiError = null,
      )
    }
    smartAutoController.onOutdoorAqiChanged(_state.value.status, reading)
    reading
  }

  fun saveOutdoorConfigOnly(
    latitude: Double?,
    longitude: Double?,
    locationLabel: String,
    waqiToken: String,
  ) {
    val updated = _state.value.config.copy(
      latitude = latitude,
      longitude = longitude,
      locationLabel = locationLabel.trim(),
      waqiToken = waqiToken.trim(),
    )
    configStore.save(updated)
    _state.update { it.copy(config = updated) }
  }

  suspend fun discoverLanDevices(): Result<List<DiscoveredDevice>> = runCatching {
    client.discoverDevices()
  }

  suspend fun testAndSaveConfig(
    ip: String,
    token: String,
    nickname: String,
    profilePreference: ProfilePreference,
    cloudDeviceId: String = _state.value.config.cloudDeviceId,
    cloudRegion: String = _state.value.config.cloudRegion,
    cloudEnabled: Boolean = _state.value.config.cloudEnabled,
    preDetectedModelId: String? = _state.value.config.detectedModelId,
  ): Result<PurifierStatus> {
    val cleanIp = ip.trim()
    val cleanToken = token.trim().replace(":", "").replace("-", "").replace(" ", "").lowercase()
    val cleanDid = cloudDeviceId.trim()
    val cleanRegion = cloudRegion.trim().lowercase()
    val cloudReady = cloudEnabled && cleanDid.isNotBlank() && cleanRegion.isNotBlank() && smartAutoController.canUseCloud()
    val hasValidLocal = cleanIp.isNotEmpty() &&
      cleanToken.length == 32 &&
      cleanToken.all { it in '0'..'9' || it in 'a'..'f' }

    return runCatching {
      if (!cloudReady) {
        require(cleanIp.isNotEmpty()) { "Enter the purifier's local IP address (or link via Xiaomi Cloud above)." }
        require(cleanToken.length == 32 && cleanToken.all { it in '0'..'9' || it in 'a'..'f' }) {
          "Device token must be 32 hexadecimal characters."
        }
      } else if (cleanIp.isNotEmpty() || cleanToken.isNotEmpty()) {
        require(hasValidLocal) { "Local IP/token is incomplete — fill both or clear them to use Cloud only." }
      }

      val previousConfig = _state.value.config
      val stagedConfig = previousConfig.copy(
        ip = cleanIp,
        token = cleanToken,
        nickname = nickname.trim().ifBlank { previousConfig.nickname },
        profilePreference = profilePreference,
        cloudDeviceId = cleanDid,
        cloudRegion = cleanRegion,
        cloudEnabled = cloudEnabled,
        detectedModelId = preDetectedModelId,
      )
      // Temporarily expose staged cloud link to HybridMiioTransport / XiaomiCloudTransport during Test & Save.
      configStore.save(stagedConfig)
      _state.update { it.copy(config = stagedConfig) }
      try {
        val info: DeviceInfo = client.fetchDeviceInfo(cleanIp, cleanToken)
        val status = client.fetchStatus(
          ip = cleanIp,
          tokenHex = cleanToken,
          profilePreference = profilePreference,
          knownModelId = info.model ?: preDetectedModelId,
          knownFirmware = info.firmwareVersion,
        )
        val newConfig = stagedConfig.copy(
          nickname = nickname.trim().ifBlank { PurifierProfiles.friendlyModelName(info.model ?: preDetectedModelId) },
          detectedModelId = info.model ?: preDetectedModelId,
          detectedFirmware = info.firmwareVersion,
        )
        configStore.save(newConfig)
        configStore.saveCachedStatus(status)
        consecutivePollFailures = 0
        val route = smartAutoController.activeTransportRoute().let { detected ->
          if (detected != TransportRoute.NONE) detected
          else if (smartAutoController.isOnWifi() && newConfig.hasLocalCredentials) TransportRoute.LOCAL_WIFI
          else TransportRoute.XIAOMI_CLOUD
        }
        _state.update {
          it.copy(
            config = newConfig,
            status = status,
            connectionStatus = ConnectionStatus.Connected,
            transportRoute = route,
            actionError = null,
            smartAutoEvaluation = status.pm25?.let { pm ->
              CurveEvaluator.evaluate(pm.toDouble(), newConfig.curveBands)
            },
          )
        }
        smartAutoController.onStatusChanged(status)
        status
      } catch (ex: Exception) {
        configStore.save(previousConfig)
        _state.update { it.copy(config = previousConfig) }
        throw ex
      }
    }
  }

  fun saveConfigWithoutTesting(
    ip: String,
    token: String,
    nickname: String,
    profilePreference: ProfilePreference,
    cloudDeviceId: String = _state.value.config.cloudDeviceId,
    cloudRegion: String = _state.value.config.cloudRegion,
    cloudEnabled: Boolean = _state.value.config.cloudEnabled,
    detectedModelId: String? = null,
  ) {
    val cleanIp = ip.trim()
    val cleanToken = token.trim().replace(":", "").replace("-", "").replace(" ", "").lowercase()
    val cleanDid = cloudDeviceId.trim()
    val cleanRegion = cloudRegion.trim().lowercase()
    val previous = _state.value.config
    val endpointChanged = cleanIp != previous.ip ||
      cleanToken != previous.token ||
      cleanDid != previous.cloudDeviceId ||
      cleanRegion != previous.cloudRegion
    val resolvedModelId = detectedModelId ?: if (endpointChanged) null else previous.detectedModelId
    val updated = previous.copy(
      ip = cleanIp,
      token = cleanToken,
      nickname = nickname.trim().ifBlank { "Mi Air Purifier 3" },
      profilePreference = profilePreference,
      cloudDeviceId = cleanDid,
      cloudRegion = cleanRegion,
      cloudEnabled = cloudEnabled,
      detectedModelId = resolvedModelId,
      detectedFirmware = if (endpointChanged) null else previous.detectedFirmware,
    )
    configStore.save(updated)
    if (endpointChanged) {
      configStore.saveCachedStatus(null)
    }
    _state.update {
      it.copy(
        config = updated,
        status = if (endpointChanged) null else it.status,
        transportRoute = if (endpointChanged) TransportRoute.NONE else it.transportRoute,
        connectionStatus = when {
          !updated.isConfigured -> ConnectionStatus.Unconfigured
          endpointChanged || it.status == null -> ConnectionStatus.Connecting
          else -> it.connectionStatus
        },
      )
    }
  }

  fun saveCloudLink(
    cloudDeviceId: String,
    cloudRegion: String,
    cloudEnabled: Boolean,
    detectedModelId: String? = null,
  ) {
    val previous = _state.value.config
    val updated = previous.copy(
      cloudDeviceId = cloudDeviceId.trim(),
      cloudRegion = cloudRegion.trim().lowercase(),
      cloudEnabled = cloudEnabled,
      detectedModelId = detectedModelId ?: previous.detectedModelId,
    )
    configStore.save(updated)
    _state.update {
      it.copy(
        config = updated,
        connectionStatus = when {
          !updated.isConfigured -> ConnectionStatus.Unconfigured
          it.status == null && it.connectionStatus == ConnectionStatus.Unconfigured -> ConnectionStatus.Connecting
          else -> it.connectionStatus
        },
      )
    }
  }

  fun enableSmartAuto() {
    val updated = _state.value.config.copy(smartAutoEnabled = true)
    configStore.save(updated)
    decisionState = CurveDecisionState()
    _state.update { it.copy(config = updated) }
    if (shouldRunBackgroundService(updated)) {
      smartAutoController.startService()
    }
    val current = _state.value.status
    if (current != null && current.pm25 != null) {
      val eval = CurveEvaluator.evaluate(current.pm25.toDouble(), updated.curveBands)
      runCommand(
        disableSmartAuto = false,
        optimisticUpdate = {
          it.copy(
            isOn = true,
            mode = PurifierMode.FAVORITE,
            favoriteLevel = if (it.spec.supportsFavoriteLevel) eval.targetLevel else it.favoriteLevel,
            favoriteRpm = if (it.spec.supportsFavoriteRpm) eval.targetRpm else it.favoriteRpm,
          )
        },
      ) { _, _, _, s ->
        applySmartAutoCurveIfNeeded(updated, s, eval, allowPowerOn = true)
      }
    } else if (current != null) {
      runCommand(
        disableSmartAuto = false,
        optimisticUpdate = { it.copy(isOn = true) },
      ) { ip, token, spec, _ ->
        client.setPower(ip, token, spec, true)
      }
    } else {
      scope.launch { refreshOnce(showSpinner = true) }
    }
  }

  fun updateCurveSettings(
    bands: List<CurveBandSetting>,
    backgroundOnWifi: Boolean,
    allowCloudBackground: Boolean = _state.value.config.smartAutoAllowCloud,
  ) {
    val updated = _state.value.config.copy(
      curveBands = bands,
      smartAutoBackgroundOnWifi = backgroundOnWifi,
      smartAutoAllowCloud = allowCloudBackground,
    )
    configStore.save(updated)
    decisionState = CurveDecisionState()
    _state.update { state ->
      state.copy(
        config = updated,
        smartAutoEvaluation = state.status?.pm25?.let { CurveEvaluator.evaluate(it.toDouble(), bands) },
      )
    }
    if (updated.smartAutoEnabled) {
      if (shouldRunBackgroundService(updated)) {
        smartAutoController.startService()
      } else {
        smartAutoController.stopService()
      }
      scope.launch { refreshOnce(showSpinner = false) }
    }
  }

  suspend fun togglePowerFromWidget(): PurifierStatus? {
    val cfg = _state.value.config
    val onWifi = smartAutoController.isOnWifi()
    if (!cfg.isConfigured || !canReachPurifier(cfg, onWifi)) return null
    val current = _state.value.status ?: client.fetchStatus(
      ip = cfg.ip,
      tokenHex = cfg.token,
      profilePreference = cfg.profilePreference,
      knownModelId = cfg.detectedModelId,
      knownFirmware = cfg.detectedFirmware,
    )
    val nextOn = !current.isOn
    if (!nextOn) {
      if (cfg.smartAutoEnabled) disableSmartAutoInternal()
      client.setPower(cfg.ip, cfg.token, current.spec, false)
    } else {
      val updatedCfg = cfg.copy(smartAutoEnabled = true)
      configStore.save(updatedCfg)
      decisionState = CurveDecisionState()
      _state.update { it.copy(config = updatedCfg) }
      if (shouldRunBackgroundService(updatedCfg)) {
        smartAutoController.startService()
      }
      val pm = current.pm25?.toDouble()
      if (pm != null) {
        val eval = CurveEvaluator.evaluate(pm, updatedCfg.curveBands)
        applySmartAutoCurveIfNeeded(updatedCfg, current, eval, allowPowerOn = true)
      } else {
        client.setPower(cfg.ip, cfg.token, current.spec, true)
      }
    }
    delay(250)
    val updatedStatus = client.fetchStatus(
      ip = cfg.ip,
      tokenHex = cfg.token,
      profilePreference = cfg.profilePreference,
      knownModelId = cfg.detectedModelId,
      knownFirmware = cfg.detectedFirmware,
    )
    configStore.saveCachedStatus(updatedStatus)
    consecutivePollFailures = 0
    val route = smartAutoController.activeTransportRoute().let { detected ->
      if (detected != TransportRoute.NONE) detected
      else if (onWifi && cfg.hasLocalCredentials) TransportRoute.LOCAL_WIFI
      else TransportRoute.XIAOMI_CLOUD
    }
    _state.update {
      it.copy(
        status = updatedStatus,
        connectionStatus = ConnectionStatus.Connected,
        transportRoute = route,
      )
    }
    smartAutoController.onStatusChanged(updatedStatus)
    return updatedStatus
  }

  fun clearError() {
    _state.update { it.copy(actionError = null) }
  }

  fun setPower(on: Boolean) {
    if (on) {
      enableSmartAuto()
      return
    }
    runCommand(
      disableSmartAuto = true,
      optimisticUpdate = { it.copy(isOn = false) },
    ) { ip, token, spec, _ ->
      client.setPower(ip, token, spec, false)
    }
  }

  fun setMode(mode: PurifierMode) = runCommand(
    disableSmartAuto = true,
    optimisticUpdate = { it.copy(isOn = true, mode = mode) },
  ) { ip, token, spec, current ->
    client.setMode(ip, token, spec, mode, ensurePowerOn = !current.isOn)
  }

  fun setManualFanLevel(level: Int) = runCommand(
    disableSmartAuto = true,
    optimisticUpdate = {
      val newMode = if (PurifierMode.FAN in it.spec.supportedModes) PurifierMode.FAN else it.mode
      it.copy(isOn = true, mode = newMode, fanLevel = level)
    },
  ) { ip, token, spec, current ->
    client.setManualFanLevel(ip, token, spec, level, ensurePowerOn = !current.isOn)
  }

  fun setFavoriteLevel(level: Int) = runCommand(
    disableSmartAuto = true,
    optimisticUpdate = { it.copy(isOn = true, mode = PurifierMode.FAVORITE, favoriteLevel = level) },
  ) { ip, token, spec, current ->
    client.setFavoriteLevel(ip, token, spec, level, ensurePowerOn = !current.isOn)
  }

  fun setFavoriteRpm(rpm: Int) = runCommand(
    disableSmartAuto = true,
    optimisticUpdate = { it.copy(isOn = true, mode = PurifierMode.FAVORITE, favoriteRpm = rpm) },
  ) { ip, token, spec, current ->
    client.setFavoriteRpm(ip, token, spec, rpm, ensurePowerOn = !current.isOn)
  }

  fun setBuzzer(on: Boolean) = runCommand(
    disableSmartAuto = false,
    optimisticUpdate = { it.copy(buzzerOn = on) },
  ) { ip, token, spec, _ ->
    client.setBuzzer(ip, token, spec, on)
  }

  fun setChildLock(on: Boolean) = runCommand(
    disableSmartAuto = false,
    optimisticUpdate = { it.copy(childLockOn = on) },
  ) { ip, token, spec, _ ->
    client.setChildLock(ip, token, spec, on)
  }

  fun setLed(on: Boolean) = runCommand(
    disableSmartAuto = false,
    optimisticUpdate = { it.copy(ledOn = on) },
  ) { ip, token, spec, _ ->
    client.setLed(ip, token, spec, on)
  }

  fun setLedBrightness(mode: LedBrightnessMode) = runCommand(
    disableSmartAuto = false,
    optimisticUpdate = { it.copy(ledBrightness = mode, ledOn = mode != LedBrightnessMode.OFF) },
  ) { ip, token, spec, _ ->
    client.setLedBrightness(ip, token, spec, mode)
  }

  fun setLedBrightnessLevel(level: Int) = runCommand(
    disableSmartAuto = false,
    optimisticUpdate = { it.copy(ledBrightnessLevel = level) },
  ) { ip, token, spec, _ ->
    client.setLedBrightnessLevel(ip, token, spec, level)
  }

  private fun disableSmartAutoInternal() {
    val cfg = _state.value.config
    if (cfg.smartAutoEnabled) {
      val updated = cfg.copy(smartAutoEnabled = false)
      configStore.save(updated)
      _state.update { it.copy(config = updated) }
    }
    smartAutoController.stopService()
  }

  private fun runCommand(
    disableSmartAuto: Boolean,
    optimisticUpdate: (PurifierStatus) -> PurifierStatus,
    block: suspend (ip: String, token: String, spec: PurifierProfileSpec, current: PurifierStatus) -> Unit,
  ) {
    if (disableSmartAuto) {
      disableSmartAutoInternal()
    }
    val snapshot = _state.value
    val currentStatus = snapshot.status ?: return
    val config = snapshot.config
    if (!config.isConfigured) return

    _state.update {
      it.copy(
        status = optimisticUpdate(currentStatus),
        isBusy = true,
        actionError = null,
      )
    }

    scope.launch {
      try {
        block(config.ip, config.token, currentStatus.spec, currentStatus)
        delay(250)
        refreshOnce(showSpinner = false)
      } catch (ce: CancellationException) {
        throw ce
      } catch (ex: Exception) {
        _state.update {
          it.copy(
            status = currentStatus,
            actionError = ex.message ?: "Command failed",
          )
        }
      } finally {
        _state.update { it.copy(isBusy = false) }
      }
    }
  }

  companion object {
    private const val OUTDOOR_REFRESH_MS = 15 * 60_000L
  }
}
