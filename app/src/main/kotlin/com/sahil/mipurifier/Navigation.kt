package com.sahil.mipurifier

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.sahil.mipurifier.ui.MainViewModel
import com.sahil.mipurifier.ui.curve.CurveEditorScreen
import com.sahil.mipurifier.ui.dashboard.DashboardScreen
import com.sahil.mipurifier.ui.settings.SettingsScreen

@Composable
fun MainNavigation(viewModelFactory: MainViewModel.Factory) {
  val viewModel: MainViewModel = viewModel(factory = viewModelFactory)
  val repoState by viewModel.repoState.collectAsStateWithLifecycle()
  val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.onForegroundStarted()
        Lifecycle.Event.ON_STOP -> viewModel.onForegroundStopped()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      viewModel.onForegroundStopped()
    }
  }

  val backStack = rememberNavBackStack(Dashboard)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider = entryProvider {
      entry<Dashboard> {
        DashboardScreen(
          state = repoState,
          onOpenSettings = {
            viewModel.syncSettingsDraft()
            backStack.add(Settings)
          },
          onOpenCurveEditor = { backStack.add(CurveEditor) },
          onRefresh = viewModel::refreshNow,
          onPowerToggle = viewModel::setPower,
          onEnableSmartAuto = viewModel::enableSmartAuto,
          onModeSelected = viewModel::setMode,
          onFanLevelSelected = viewModel::setManualFanLevel,
          onFavoriteLevelChanged = viewModel::setFavoriteLevel,
          onFavoriteRpmChanged = viewModel::setFavoriteRpm,
          onBuzzerToggle = viewModel::setBuzzer,
          onChildLockToggle = viewModel::setChildLock,
          onLedBrightnessSelected = viewModel::setLedBrightness,
          onLedBrightnessLevelChanged = viewModel::setLedBrightnessLevel,
          onDismissError = viewModel::clearActionError,
        )
      }
      entry<CurveEditor> {
        CurveEditorScreen(
          bands = repoState.config.curveBands,
          backgroundOnWifi = repoState.config.smartAutoBackgroundOnWifi,
          currentRoomPm25 = repoState.status?.pm25,
          onBack = { backStack.removeLastOrNull() },
          onSaveSettings = viewModel::updateCurveSettings,
          allowCloudBackground = repoState.config.smartAutoAllowCloud,
          showCloudBackgroundOption = repoState.config.hasCloudDevice,
          onSaveCloudBackground = { allowCloud ->
            viewModel.updateCurveSettings(
              bands = repoState.config.curveBands,
              backgroundOnWifi = repoState.config.smartAutoBackgroundOnWifi,
              allowCloudBackground = allowCloud,
            )
          },
        )
      }
      entry<Settings> {
        SettingsScreen(
          uiState = settingsState,
          onBack = {
            viewModel.cancelCloudLogin()
            backStack.removeLastOrNull()
          },
          onScanLan = viewModel::scanLanDevices,
          onSelectDiscovered = viewModel::selectDiscoveredDevice,
          onIpChange = viewModel::updateIp,
          onTokenChange = viewModel::updateToken,
          onNicknameChange = viewModel::updateNickname,
          onProfileChange = viewModel::updateProfilePreference,
          onTestAndSave = {
            viewModel.testAndSave(
              onSuccess = { backStack.removeLastOrNull() },
            )
          },
          onSaveWithoutTesting = {
            viewModel.saveWithoutTesting(
              onDone = { backStack.removeLastOrNull() },
            )
          },
          onCityQueryChange = viewModel::updateCityQuery,
          onSearchCities = viewModel::searchCities,
          onSelectCity = viewModel::selectCityResult,
          onWaqiTokenChange = viewModel::updateWaqiToken,
          onTestStation = viewModel::testAndSaveStation,
          onStartLocationResolve = { viewModel.setLocationResolving(true) },
          onLocationResolved = viewModel::onLocationResolved,
          onLocationError = viewModel::onLocationError,
          onSelectCloudServer = viewModel::selectCloudServer,
          onStartCloudLogin = viewModel::startCloudLogin,
          onCancelCloudLogin = viewModel::cancelCloudLogin,
          onRefreshCloudDevices = viewModel::refreshCloudDevices,
          onSelectCloudDevice = viewModel::selectCloudDevice,
          onCloudEnabledChange = viewModel::updateCloudEnabled,
          onClearCloudLink = viewModel::clearCloudLink,
          onSignOutCloud = viewModel::signOutCloud,
        )
      }
    },
  )
}
