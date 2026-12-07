package com.sahil.mipurifier.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sahil.mipurifier.data.CitySearchResult
import com.sahil.mipurifier.data.PurifierConfig
import com.sahil.mipurifier.data.PurifierRepoState
import com.sahil.mipurifier.data.PurifierRepository
import com.sahil.mipurifier.protocol.CurveBandSetting
import com.sahil.mipurifier.protocol.DiscoveredDevice
import com.sahil.mipurifier.protocol.LedBrightnessMode
import com.sahil.mipurifier.protocol.ProfilePreference
import com.sahil.mipurifier.protocol.PurifierMode
import com.sahil.mipurifier.protocol.PurifierProfiles
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
  val ip: String = "",
  val token: String = "",
  val nickname: String = "Mi Air Purifier 3",
  val profilePreference: ProfilePreference = ProfilePreference.AUTO,
  val isScanning: Boolean = false,
  val discoveredDevices: List<DiscoveredDevice> = emptyList(),
  val scanMessage: String? = null,
  val isTesting: Boolean = false,
  val testResultMessage: String? = null,
  val testErrorMessage: String? = null,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val locationLabel: String = "",
  val waqiToken: String = "",
  val cityQuery: String = "",
  val isSearchingCity: Boolean = false,
  val cityResults: List<CitySearchResult> = emptyList(),
  val isResolvingLocation: Boolean = false,
  val isTestingStation: Boolean = false,
  val stationSuccessMessage: String? = null,
  val stationErrorMessage: String? = null,
)

class MainViewModel(
  private val repository: PurifierRepository,
) : ViewModel() {

  val repoState: StateFlow<PurifierRepoState> = repository.state

  private val _settingsState = MutableStateFlow(fromConfig(repository.state.value.config))
  val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

  fun onForegroundStarted() {
    repository.startPolling()
  }

  fun onForegroundStopped() {
    repository.stopPolling()
  }

  fun refreshNow() {
    viewModelScope.launch {
      repository.refreshOnce(showSpinner = true)
      if (repository.state.value.config.hasLocation) {
        repository.refreshOutdoorAqi(force = true)
      }
    }
  }

  fun syncSettingsDraft() {
    val cfg = repository.state.value.config
    _settingsState.update {
      it.copy(
        ip = cfg.ip,
        token = cfg.token,
        nickname = cfg.nickname,
        profilePreference = cfg.profilePreference,
        latitude = cfg.latitude,
        longitude = cfg.longitude,
        locationLabel = cfg.locationLabel,
        waqiToken = cfg.waqiToken,
        testResultMessage = null,
        testErrorMessage = null,
        stationSuccessMessage = null,
        stationErrorMessage = null,
        cityResults = emptyList(),
      )
    }
  }

  fun updateIp(ip: String) {
    _settingsState.update { it.copy(ip = ip, testErrorMessage = null, testResultMessage = null) }
  }

  fun updateToken(token: String) {
    _settingsState.update { it.copy(token = token, testErrorMessage = null, testResultMessage = null) }
  }

  fun updateNickname(nickname: String) {
    _settingsState.update { it.copy(nickname = nickname) }
  }

  fun updateProfilePreference(pref: ProfilePreference) {
    _settingsState.update { it.copy(profilePreference = pref) }
  }

  fun selectDiscoveredDevice(device: DiscoveredDevice) {
    _settingsState.update {
      it.copy(
        ip = device.ip,
        token = device.tokenHexIfExposed ?: it.token,
        testErrorMessage = null,
        testResultMessage = null,
      )
    }
  }

  fun updateCityQuery(query: String) {
    _settingsState.update { it.copy(cityQuery = query, stationErrorMessage = null) }
  }

  fun updateWaqiToken(token: String) {
    _settingsState.update {
      it.copy(waqiToken = token, stationErrorMessage = null, stationSuccessMessage = null)
    }
  }

  fun setLocationResolving(resolving: Boolean) {
    _settingsState.update { it.copy(isResolvingLocation = resolving, stationErrorMessage = null) }
  }

  fun onLocationResolved(lat: Double, lon: Double, label: String) {
    _settingsState.update {
      it.copy(
        latitude = lat,
        longitude = lon,
        locationLabel = label,
        isResolvingLocation = false,
        stationErrorMessage = null,
        stationSuccessMessage = null,
      )
    }
    testAndSaveStation()
  }

  fun onLocationError(message: String) {
    _settingsState.update {
      it.copy(isResolvingLocation = false, stationErrorMessage = message)
    }
  }

  fun searchCities() {
    val q = _settingsState.value.cityQuery.trim()
    if (q.isEmpty()) return
    _settingsState.update { it.copy(isSearchingCity = true, stationErrorMessage = null) }
    viewModelScope.launch {
      repository.searchCities(q).fold(
        onSuccess = { results ->
          _settingsState.update {
            it.copy(
              isSearchingCity = false,
              cityResults = results,
              stationErrorMessage = if (results.isEmpty()) "No matching locations found." else null,
            )
          }
        },
        onFailure = { ex ->
          _settingsState.update {
            it.copy(
              isSearchingCity = false,
              stationErrorMessage = ex.message ?: "City search failed",
            )
          }
        },
      )
    }
  }

  fun selectCityResult(city: CitySearchResult) {
    _settingsState.update {
      it.copy(
        latitude = city.latitude,
        longitude = city.longitude,
        locationLabel = city.displayLabel,
        cityResults = emptyList(),
        cityQuery = "",
      )
    }
    testAndSaveStation()
  }

  fun testAndSaveStation() {
    val draft = _settingsState.value
    val lat = draft.latitude
    val lon = draft.longitude
    if (lat == null || lon == null) {
      _settingsState.update {
        it.copy(stationErrorMessage = "Set your home location first (tap Use Current Location or Search City).")
      }
      return
    }
    _settingsState.update {
      it.copy(isTestingStation = true, stationSuccessMessage = null, stationErrorMessage = null)
    }
    viewModelScope.launch {
      repository.testAndSaveOutdoorStation(
        latitude = lat,
        longitude = lon,
        locationLabel = draft.locationLabel,
        waqiToken = draft.waqiToken,
      ).fold(
        onSuccess = { reading ->
          val distStr = reading.distanceKm?.let {
            String.format(Locale.getDefault(), " (%.1f km)", it)
          }.orEmpty()
          val pmStr = reading.outdoorPm25?.let { "PM2.5 ${it.roundToInt()} μg/m³ · " }.orEmpty()
          val sourceTag = if (reading.isPhysicalStation) "" else " · Add WAQI key for physical station"
          _settingsState.update {
            it.copy(
              isTestingStation = false,
              stationSuccessMessage = "Found: ${reading.stationName}$distStr · ${pmStr}AQI ${reading.aqi}$sourceTag",
              stationErrorMessage = null,
            )
          }
        },
        onFailure = { ex ->
          _settingsState.update {
            it.copy(
              isTestingStation = false,
              stationSuccessMessage = null,
              stationErrorMessage = ex.message ?: "Failed to fetch station AQI",
            )
          }
        },
      )
    }
  }

  fun scanLanDevices() {
    _settingsState.update { it.copy(isScanning = true, scanMessage = null) }
    viewModelScope.launch {
      val result = repository.discoverLanDevices()
      result.fold(
        onSuccess = { devices ->
          _settingsState.update {
            it.copy(
              isScanning = false,
              discoveredDevices = devices,
              scanMessage = if (devices.isEmpty()) {
                "No miIO devices found on this Wi-Fi. Make sure your phone is on the same home Wi-Fi."
              } else {
                "Found ${devices.size} device(s). Tap one to fill in its IP."
              },
            )
          }
        },
        onFailure = { ex ->
          _settingsState.update {
            it.copy(
              isScanning = false,
              scanMessage = "Scan failed: ${ex.message ?: "network error"}",
            )
          }
        },
      )
    }
  }

  fun testAndSave(onSuccess: () -> Unit = {}) {
    val draft = _settingsState.value
    _settingsState.update { it.copy(isTesting = true, testResultMessage = null, testErrorMessage = null) }
    viewModelScope.launch {
      val result = repository.testAndSaveConfig(
        ip = draft.ip,
        token = draft.token,
        nickname = draft.nickname,
        profilePreference = draft.profilePreference,
      )
      result.fold(
        onSuccess = { status ->
          val friendly = PurifierProfiles.friendlyModelName(status.modelId)
          val pmText = status.pm25?.let { "PM2.5: $it μg/m³" } ?: "Connected"
          _settingsState.update {
            it.copy(
              isTesting = false,
              nickname = repository.state.value.config.nickname,
              testResultMessage = "Connected to $friendly ($pmText)",
              testErrorMessage = null,
            )
          }
          onSuccess()
        },
        onFailure = { ex ->
          _settingsState.update {
            it.copy(
              isTesting = false,
              testResultMessage = null,
              testErrorMessage = ex.message ?: "Failed to connect",
            )
          }
        },
      )
    }
  }

  fun saveWithoutTesting(onDone: () -> Unit) {
    val draft = _settingsState.value
    repository.saveConfigWithoutTesting(
      ip = draft.ip,
      token = draft.token,
      nickname = draft.nickname,
      profilePreference = draft.profilePreference,
    )
    repository.saveOutdoorConfigOnly(
      latitude = draft.latitude,
      longitude = draft.longitude,
      locationLabel = draft.locationLabel,
      waqiToken = draft.waqiToken,
    )
    onDone()
  }

  fun enableSmartAuto() = repository.enableSmartAuto()
  fun updateCurveSettings(bands: List<CurveBandSetting>, backgroundOnWifi: Boolean) =
    repository.updateCurveSettings(bands, backgroundOnWifi)

  fun setPower(on: Boolean) = repository.setPower(on)
  fun setMode(mode: PurifierMode) = repository.setMode(mode)
  fun setManualFanLevel(level: Int) = repository.setManualFanLevel(level)
  fun setFavoriteLevel(level: Int) = repository.setFavoriteLevel(level)
  fun setFavoriteRpm(rpm: Int) = repository.setFavoriteRpm(rpm)
  fun setBuzzer(on: Boolean) = repository.setBuzzer(on)
  fun setChildLock(on: Boolean) = repository.setChildLock(on)
  fun setLed(on: Boolean) = repository.setLed(on)
  fun setLedBrightness(mode: LedBrightnessMode) = repository.setLedBrightness(mode)
  fun setLedBrightnessLevel(level: Int) = repository.setLedBrightnessLevel(level)
  fun clearActionError() = repository.clearError()

  private fun fromConfig(config: PurifierConfig) = SettingsUiState(
    ip = config.ip,
    token = config.token,
    nickname = config.nickname,
    profilePreference = config.profilePreference,
    latitude = config.latitude,
    longitude = config.longitude,
    locationLabel = config.locationLabel,
    waqiToken = config.waqiToken,
  )

  class Factory(private val repository: PurifierRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(repository) as T
  }
}
