package com.sahil.mipurifier.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.sahil.mipurifier.data.ConnectionStatus
import com.sahil.mipurifier.data.OutdoorAqiReading
import com.sahil.mipurifier.data.PurifierConfig
import com.sahil.mipurifier.data.PurifierRepoState
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.CurveEvaluator
import com.sahil.mipurifier.protocol.LedBrightnessMode
import com.sahil.mipurifier.protocol.PurifierMode
import com.sahil.mipurifier.protocol.PurifierProfiles
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.ui.dashboard.DashboardScreen
import com.sahil.mipurifier.ui.theme.MiPurifierTheme
import org.junit.Rule
import org.junit.Test

class DashboardScreenTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun dashboard_displaysRoomPm25OutdoorStationAndSmartModes() {
    val spec = PurifierProfiles.forModel("zhimi.airpurifier.mb3")
    val bands = AirQualityBands.defaultKeepUnder50()
    val state = PurifierRepoState(
      config = PurifierConfig(
        ip = "192.168.1.4",
        token = "a".repeat(32),
        nickname = "Living Room",
        detectedModelId = "zhimi.airpurifier.mb3",
        smartAutoEnabled = true,
        latitude = 28.4595,
        longitude = 77.0266,
        locationLabel = "Gurugram",
        waqiToken = "test",
      ),
      connectionStatus = ConnectionStatus.Connected,
      outdoorAqi = OutdoorAqiReading(
        aqi = 182,
        stationName = "Sector 51 Station",
        distanceKm = 1.8,
        isPhysicalStation = true,
        outdoorPm25 = 110.0,
        observedAt = "2026-12-06 12:30:00",
        fetchedAtEpochMs = 0L,
      ),
      smartAutoEvaluation = CurveEvaluator.evaluate(14.0, bands),
      status = PurifierStatus(
        modelId = "zhimi.airpurifier.mb3",
        firmwareVersion = "2.0.5",
        spec = spec,
        isOn = true,
        mode = PurifierMode.FAVORITE,
        fanLevel = 2,
        favoriteLevel = 4,
        favoriteRpm = 880,
        motorSpeedRpm = 620,
        pm25 = 14,
        humidityPercent = 47,
        temperatureC = 24.2f,
        filterLifePercent = 85,
        filterHoursUsed = 320,
        buzzerOn = true,
        ledOn = true,
        ledBrightness = LedBrightnessMode.BRIGHT,
        ledBrightnessLevel = null,
        childLockOn = false,
        lastUpdatedEpochMs = 0L,
      ),
    )

    composeTestRule.setContent {
      MiPurifierTheme(dynamicColor = false) {
        DashboardScreen(
          state = state,
          onOpenSettings = {},
          onOpenCurveEditor = {},
          onRefresh = {},
          onPowerToggle = {},
          onEnableSmartAuto = {},
          onModeSelected = {},
          onFanLevelSelected = {},
          onFavoriteLevelChanged = {},
          onFavoriteRpmChanged = {},
          onBuzzerToggle = {},
          onChildLockToggle = {},
          onLedBrightnessSelected = {},
          onLedBrightnessLevelChanged = {},
          onDismissError = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Living Room").assertIsDisplayed()
    composeTestRule.onNodeWithText("14").assertIsDisplayed()
    composeTestRule.onNodeWithText("110").assertIsDisplayed()
    composeTestRule.onNodeWithText("182").assertIsDisplayed()
    composeTestRule.onNodeWithText("Sector 51 Station").assertIsDisplayed()
    composeTestRule.onNodeWithText("Turn Off").assertIsDisplayed()
    composeTestRule.onNodeWithText("Smart (<50)").assertIsDisplayed()
    composeTestRule.onNodeWithText("Mi Auto").assertIsDisplayed()
    composeTestRule.onNodeWithText("85%").assertIsDisplayed()
  }
}
