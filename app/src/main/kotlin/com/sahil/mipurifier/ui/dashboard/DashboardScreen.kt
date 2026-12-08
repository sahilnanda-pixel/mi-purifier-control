package com.sahil.mipurifier.ui.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sahil.mipurifier.data.ConnectionStatus
import com.sahil.mipurifier.data.OutdoorAqiReading
import com.sahil.mipurifier.data.PurifierConfig
import com.sahil.mipurifier.data.PurifierRepoState
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.CurveEvaluation
import com.sahil.mipurifier.protocol.CurveEvaluator
import com.sahil.mipurifier.protocol.LedBrightnessMode
import com.sahil.mipurifier.protocol.ProfilePreference
import com.sahil.mipurifier.protocol.PurifierKey
import com.sahil.mipurifier.protocol.PurifierMode
import com.sahil.mipurifier.protocol.PurifierProfiles
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.protocol.TransportRoute
import com.sahil.mipurifier.ui.theme.BandSurfacePalette
import com.sahil.mipurifier.ui.theme.LocalIsDarkTheme
import com.sahil.mipurifier.ui.theme.MiPurifierTheme
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
  state: PurifierRepoState,
  onOpenSettings: () -> Unit,
  onOpenCurveEditor: () -> Unit,
  onRefresh: () -> Unit,
  onPowerToggle: (Boolean) -> Unit,
  onEnableSmartAuto: () -> Unit,
  onModeSelected: (PurifierMode) -> Unit,
  onFanLevelSelected: (Int) -> Unit,
  onFavoriteLevelChanged: (Int) -> Unit,
  onFavoriteRpmChanged: (Int) -> Unit,
  onBuzzerToggle: (Boolean) -> Unit,
  onChildLockToggle: (Boolean) -> Unit,
  onLedBrightnessSelected: (LedBrightnessMode) -> Unit,
  onLedBrightnessLevelChanged: (Int) -> Unit,
  onDismissError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(state.actionError) {
    val msg = state.actionError ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    onDismissError()
  }

  val modelSubtitle = PurifierProfiles.friendlyModelName(state.status?.modelId ?: state.config.detectedModelId)

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
        ),
        title = {
          Column {
            Text(
              text = state.config.nickname,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
            )
            ConnectionSubtitle(
              modelLabel = modelSubtitle,
              connectionStatus = state.connectionStatus,
              transportRoute = state.transportRoute,
            )
          }
        },
        actions = {
          Row(
            modifier = Modifier.padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (state.config.isConfigured) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              ) {
                IconButton(
                  onClick = onRefresh,
                  enabled = !state.isRefreshing,
                  modifier = Modifier.size(38.dp),
                ) {
                  if (state.isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                  } else {
                    Icon(
                      Icons.Outlined.Refresh,
                      contentDescription = "Refresh status",
                      modifier = Modifier.size(19.dp),
                    )
                  }
                }
              }
            }
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(38.dp),
              ) {
                Icon(
                  Icons.Outlined.Settings,
                  contentDescription = "Purifier settings",
                  modifier = Modifier.size(19.dp),
                )
              }
            }
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (state.connectionStatus is ConnectionStatus.Unconfigured) {
        UnconfiguredCard(onOpenSettings = onOpenSettings)
      } else {
        if (state.connectionStatus is ConnectionStatus.Error) {
          ErrorBanner(
            message = state.connectionStatus.message,
            onRetry = onRefresh,
            onOpenSettings = onOpenSettings,
          )
        }

        val status = state.status
        if (status == null) {
          ConnectingCard(target = state.config.ip.ifBlank { "Xiaomi Cloud (${state.config.cloudDeviceId})" })
        } else {
          AirQualityHeroCard(
            status = status,
            smartAutoEnabled = state.config.smartAutoEnabled,
            isBusy = state.isBusy,
            onPowerToggle = onPowerToggle,
          )

          OutdoorStationStrip(
            hasLocation = state.config.hasLocation,
            outdoorAqi = state.outdoorAqi,
            isLoading = state.isLoadingOutdoorAqi,
            outdoorError = state.outdoorAqiError,
            roomPm25 = status.pm25,
            onOpenSettings = onOpenSettings,
          )

          SensorStrip(status = status)

          SpeedControlCard(
            status = status,
            smartAutoEnabled = state.config.smartAutoEnabled,
            smartAutoEvaluation = state.smartAutoEvaluation,
            onOpenCurveEditor = onOpenCurveEditor,
            onEnableSmartAuto = onEnableSmartAuto,
            onModeSelected = onModeSelected,
            onFanLevelSelected = onFanLevelSelected,
            onFavoriteLevelChanged = onFavoriteLevelChanged,
            onFavoriteRpmChanged = onFavoriteRpmChanged,
          )

          DevicePreferencesCard(
            status = status,
            onLedBrightnessSelected = onLedBrightnessSelected,
            onLedBrightnessLevelChanged = onLedBrightnessLevelChanged,
            onBuzzerToggle = onBuzzerToggle,
            onChildLockToggle = onChildLockToggle,
          )
        }
      }
      Spacer(modifier = Modifier.height(16.dp))
    }
  }
}

@Composable
private fun ConnectionSubtitle(
  modelLabel: String,
  connectionStatus: ConnectionStatus,
  transportRoute: TransportRoute,
) {
  val isDark = LocalIsDarkTheme.current
  val (dotColor, statusText) = when (connectionStatus) {
    ConnectionStatus.Unconfigured -> MaterialTheme.colorScheme.outline to "Setup needed"
    ConnectionStatus.Connecting -> Color(0xFFF0D067) to "Connecting…"
    ConnectionStatus.Connected -> when (transportRoute) {
      TransportRoute.XIAOMI_CLOUD -> (if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)) to "Xiaomi Cloud"
      TransportRoute.LOCAL_WIFI, TransportRoute.NONE ->
        (if (isDark) Color(0xFFA5C965) else Color(0xFF16A34A)) to "Local Wi-Fi"
    }
    is ConnectionStatus.Error -> Color(0xFFE86869) to "Offline"
  }
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .clip(CircleShape)
        .background(dotColor),
    )
    Text(
      text = "$modelLabel · $statusText",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun UnconfiguredCard(onOpenSettings: () -> Unit) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
  ) {
    Column(
      modifier = Modifier.padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.Air,
        contentDescription = null,
        modifier = Modifier.size(36.dp),
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Text(
        text = "Connect your Mi Air Purifier 3",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Text(
        text = "Control power, fan speed, and your Smart (<50) PM2.5 curve directly over home Wi-Fi.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
      )
      Button(
        onClick = onOpenSettings,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
      ) {
        Text("Set Up Purifier")
      }
    }
  }
}

@Composable
private fun ConnectingCard(target: String) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(24.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      CircularProgressIndicator(modifier = Modifier.size(28.dp))
      Column {
        Text("Reaching purifier…", style = MaterialTheme.typography.titleMedium)
        Text(
          text = "Connecting to $target",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun ErrorBanner(
  message: String,
  onRetry: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          Icons.Outlined.WifiOff,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onErrorContainer,
        )
        Text(
          text = "Connection issue",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onRetry) { Text("Retry") }
        OutlinedButton(onClick = onOpenSettings) { Text("Settings") }
      }
    }
  }
}

@Composable
private fun AirQualityHeroCard(
  status: PurifierStatus,
  smartAutoEnabled: Boolean,
  isBusy: Boolean,
  onPowerToggle: (Boolean) -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  val band = status.pm25?.let { AirQualityBands.forPm25(it.toDouble()) }
  val tokens = BandSurfacePalette.resolve(band, isOn = status.isOn, darkTheme = isDark)

  val animatedBg by animateColorAsState(targetValue = tokens.bg, label = "heroBg")
  val animatedBorder by animateColorAsState(targetValue = tokens.border, label = "heroBorder")
  val animatedAccent by animateColorAsState(targetValue = tokens.accent, label = "heroAccent")

  val modeLabel = when {
    !status.isOn -> "Powered Off"
    smartAutoEnabled -> "Smart (<50)"
    status.mode == PurifierMode.AUTO -> "Mi Auto"
    status.mode == PurifierMode.FAVORITE -> "Fixed"
    else -> status.mode.label
  }
  val rightStatusText = if (status.isOn && status.motorSpeedRpm != null) {
    "$modeLabel · ${status.motorSpeedRpm} RPM"
  } else {
    modeLabel
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = animatedBg),
    border = BorderStroke(1.dp, animatedBorder),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          modifier = Modifier.weight(1f, fill = false),
          shape = RoundedCornerShape(999.dp),
          color = animatedAccent,
        ) {
          Text(
            text = if (status.isOn) (band?.label ?: "Reading") else "Standby",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = tokens.badgeInk,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = rightStatusText,
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = tokens.subInk,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Column(
          modifier = Modifier
            .weight(1f)
            .padding(end = 10.dp),
        ) {
          Text(
            text = if (band != null) "Room PM2.5 · ${band.pmRangeLabel} μg/m³" else "Room PM2.5",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.subInk,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
          Row(verticalAlignment = Alignment.Bottom) {
            Text(
              text = status.pm25?.toString() ?: "--",
              style = TextStyle(
                fontSize = 50.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.5).sp,
                fontFeatureSettings = "tnum",
              ),
              color = tokens.ink,
              maxLines = 1,
              softWrap = false,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = "μg/m³",
              modifier = Modifier.padding(bottom = 8.dp),
              style = MaterialTheme.typography.titleMedium,
              color = tokens.subInk,
              maxLines = 1,
              softWrap = false,
            )
          }
        }

        Button(
          onClick = { onPowerToggle(!status.isOn) },
          enabled = !isBusy,
          shape = RoundedCornerShape(18.dp),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          border = BorderStroke(1.dp, tokens.btnBorder),
          colors = ButtonDefaults.buttonColors(
            containerColor = tokens.btnBg,
            contentColor = tokens.btnFg,
          ),
        ) {
          Icon(
            imageVector = Icons.Outlined.PowerSettingsNew,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (status.isOn) "Turn Off" else "Turn On",
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
          )
        }
      }

      SegmentedPmScaleBar(
        pm25 = status.pm25,
        activeBandId = band?.id,
        inkColor = tokens.ink,
        subInkColor = tokens.subInk,
        cardBgColor = animatedBg,
      )
    }
  }
}

@Composable
private fun SegmentedPmScaleBar(
  pm25: Int?,
  activeBandId: com.sahil.mipurifier.protocol.AqiBandId?,
  inkColor: Color,
  subInkColor: Color,
  cardBgColor: Color,
) {
  val isDark = LocalIsDarkTheme.current
  val tickFraction = ((2.0 + (50.0 - 35.5) / (55.4 - 35.5)) / AirQualityBands.ALL.size.toDouble()).toFloat()

  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val widthDp = maxWidth
      val bands = AirQualityBands.ALL

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(10.dp)
          .clip(RoundedCornerShape(999.dp)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        for (b in bands) {
          val alpha = if (activeBandId == null || b.id == activeBandId) 1f else if (isDark) 0.32f else 0.42f
          Box(
            modifier = Modifier
              .weight(1f)
              .height(10.dp)
              .background(Color(b.accentColorHex).copy(alpha = alpha)),
          )
        }
      }

      Box(
        modifier = Modifier
          .offset(x = widthDp * tickFraction - 1.dp, y = (-2).dp)
          .width(2.dp)
          .height(14.dp)
          .background(inkColor.copy(alpha = 0.85f)),
      )

      if (pm25 != null) {
        val activeIdx = bands.indexOfFirst { it.id == activeBandId }.coerceAtLeast(0)
        val b = bands[activeIdx]
        val fracInBand = ((pm25 - b.pmMin) / (b.pmMax - b.pmMin).coerceAtLeast(0.1)).coerceIn(0.0, 1.0)
        val pointerFrac = ((activeIdx + fracInBand) / bands.size.toDouble()).toFloat().coerceIn(0.02f, 0.98f)
        Box(
          modifier = Modifier
            .offset(x = widthDp * pointerFrac - 7.dp, y = (-2).dp)
            .size(14.dp)
            .clip(CircleShape)
            .background(cardBgColor)
            .padding(2.dp)
            .clip(CircleShape)
            .background(inkColor),
        )
      }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val widthDp = maxWidth
      Text(
        text = "0",
        style = MaterialTheme.typography.labelSmall,
        color = subInkColor,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.align(Alignment.CenterStart),
      )
      Text(
        text = "▲ 50 target",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = inkColor,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.offset(x = (widthDp * tickFraction - 4.dp).coerceAtLeast(18.dp)),
      )
      Text(
        text = "250+",
        style = MaterialTheme.typography.labelSmall,
        color = subInkColor,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.align(Alignment.CenterEnd),
      )
    }
  }
}

@Composable
private fun OutdoorStationStrip(
  hasLocation: Boolean,
  outdoorAqi: OutdoorAqiReading?,
  isLoading: Boolean,
  outdoorError: String?,
  roomPm25: Int?,
  onOpenSettings: () -> Unit,
) {
  if (!hasLocation) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onOpenSettings),
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          Icons.Outlined.LocationOn,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = "Add home location for nearest outdoor AQI →",
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.Medium,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    return
  }

  val isDark = LocalIsDarkTheme.current
  val band = outdoorAqi?.let { AirQualityBands.forAqi(it.aqi) }
  val bandTokens = band?.let { BandSurfacePalette.resolve(it, isOn = true, darkTheme = isDark) }
  val bg = bandTokens?.bg ?: MaterialTheme.colorScheme.surface
  val border = bandTokens?.border ?: MaterialTheme.colorScheme.outlineVariant
  val ink = bandTokens?.ink ?: MaterialTheme.colorScheme.onSurface
  val subInk = bandTokens?.subInk ?: MaterialTheme.colorScheme.onSurfaceVariant
  val advice = CurveEvaluator.computeVentilationAdvice(roomPm25, outdoorAqi?.aqi)

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onOpenSettings),
    shape = RoundedCornerShape(16.dp),
    color = bg,
    border = BorderStroke(1.dp, border),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Box(
          modifier = Modifier
            .padding(top = 4.dp)
            .size(8.dp)
            .clip(CircleShape)
            .background(band?.let { Color(it.accentColorHex) } ?: MaterialTheme.colorScheme.outline),
        )
        val titleText = when {
          outdoorAqi != null -> outdoorAqi.stationName
          isLoading -> "Finding nearest monitoring station…"
          else -> "Outdoor station unavailable"
        }
        Text(
          text = titleText,
          style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
          fontWeight = FontWeight.SemiBold,
          color = ink,
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Text(
            text = "PM2.5",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            fontWeight = FontWeight.Medium,
            color = subInk,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
          )
          Text(
            text = outdoorAqi?.outdoorPm25?.roundToInt()?.toString() ?: "--",
            style = MaterialTheme.typography.titleLarge.copy(
              fontSize = 21.sp,
              lineHeight = 24.sp,
              fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
          )
          Text(
            text = "μg/m³",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            fontWeight = FontWeight.Medium,
            color = subInk,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
          )
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Text(
            text = "AQI",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            fontWeight = FontWeight.Medium,
            color = subInk,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
          )
          Text(
            text = outdoorAqi?.aqi?.toString() ?: "--",
            style = MaterialTheme.typography.labelLarge.copy(
              fontSize = 13.sp,
              fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
          )
          band?.let {
            Text(
              text = "· ${it.label}",
              style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
              fontWeight = FontWeight.Medium,
              color = subInk,
              maxLines = 1,
              softWrap = false,
              modifier = Modifier.alignByBaseline(),
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val subtitleText = when {
          advice != null -> advice.shortText
          outdoorError != null -> outdoorError
          outdoorAqi?.isPhysicalStation == false -> "Add free WAQI key in Setup"
          else -> "Tap to configure WAQI station"
        }
        Text(
          text = subtitleText,
          style = MaterialTheme.typography.bodySmall,
          color = subInk,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        outdoorAqi?.distanceKm?.let { dist ->
          Text(
            text = String.format(Locale.getDefault(), "%.1f km", dist),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = subInk,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(start = 8.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun SensorStrip(status: PurifierStatus) {
  val tiles = buildList {
    status.temperatureC?.let {
      add(SensorTileData("Temp", String.format(Locale.getDefault(), "%.1f°C", it), Icons.Outlined.Thermostat))
    }
    status.humidityPercent?.let {
      add(SensorTileData("Humidity", "$it%", Icons.Outlined.WaterDrop))
    }
    status.filterLifePercent?.let { pct ->
      add(SensorTileData("Filter", "$pct%", Icons.Outlined.FilterAlt))
    }
    if (size < 3) {
      status.motorSpeedRpm?.let {
        add(SensorTileData("Motor", "$it", Icons.Outlined.Speed))
      }
    }
  }
  if (tiles.isEmpty()) return

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    for (tile in tiles.take(3)) {
      Card(
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = tile.icon,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = tile.label,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
            )
          }
          Text(
            text = tile.value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
          )
        }
      }
    }
  }
}

private data class SensorTileData(
  val label: String,
  val value: String,
  val icon: ImageVector,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedControlCard(
  status: PurifierStatus,
  smartAutoEnabled: Boolean,
  smartAutoEvaluation: CurveEvaluation?,
  onOpenCurveEditor: () -> Unit,
  onEnableSmartAuto: () -> Unit,
  onModeSelected: (PurifierMode) -> Unit,
  onFanLevelSelected: (Int) -> Unit,
  onFavoriteLevelChanged: (Int) -> Unit,
  onFavoriteRpmChanged: (Int) -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Mode & Fan Speed",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
        )
        TextButton(
          onClick = onOpenCurveEditor,
          contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) {
          Text("Edit Curve →", fontWeight = FontWeight.Medium)
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        ModePillChip(
          label = "Smart (<50)",
          selected = status.isOn && smartAutoEnabled,
          onClick = onEnableSmartAuto,
        )
        for (mode in status.spec.supportedModes) {
          val label = when (mode) {
            PurifierMode.AUTO -> "Mi Auto"
            PurifierMode.FAVORITE -> "Fixed"
            else -> mode.label
          }
          val selected = status.isOn && !smartAutoEnabled && status.mode == mode
          ModePillChip(
            label = label,
            selected = selected,
            onClick = { onModeSelected(mode) },
          )
        }
      }

      when {
        status.isOn && smartAutoEnabled && smartAutoEvaluation != null -> {
          val band = smartAutoEvaluation.band
          val bandTokens = BandSurfacePalette.resolve(band, isOn = true, darkTheme = LocalIsDarkTheme.current)
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = bandTokens.bg,
            border = BorderStroke(1.dp, bandTokens.border),
            modifier = Modifier
              .fillMaxWidth()
              .clickable(onClick = onOpenCurveEditor),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Active: ${band.label}",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = bandTokens.ink,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "Band ${smartAutoEvaluation.setting.minLevel}–${smartAutoEvaluation.setting.maxLevel} · ±3 μg/m³ · 30s hold",
                  style = MaterialTheme.typography.labelSmall,
                  color = bandTokens.subInk,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Text(
                text = "Level ${smartAutoEvaluation.targetLevel} / 14",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = bandTokens.ink,
                maxLines = 1,
              )
            }
          }
        }

        !smartAutoEnabled && status.isOn && status.mode == PurifierMode.FAN && status.spec.supportsFanLevels -> {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "Manual Speed Preset",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(1 to "1 · Low", 2 to "2 · Med", 3 to "3 · High").forEach { (level, title) ->
                val isSelected = status.fanLevel == level
                OutlinedButton(
                  onClick = { onFanLevelSelected(level) },
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(12.dp),
                  border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                  ),
                  colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isSelected) {
                      MaterialTheme.colorScheme.primaryContainer
                    } else {
                      Color.Transparent
                    },
                  ),
                ) {
                  Text(
                    text = title,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    softWrap = false,
                  )
                }
              }
            }
          }
        }

        !smartAutoEnabled && status.isOn && status.mode == PurifierMode.FAVORITE -> {
          if (status.spec.supportsFavoriteLevel) {
            val range = status.spec.favoriteLevelRange
            var sliderVal by remember(status.favoriteLevel) {
              mutableFloatStateOf((status.favoriteLevel ?: 6).coerceIn(range).toFloat())
            }
            var isDragging by remember { mutableStateOf(false) }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "Fixed Speed Level",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "Level ${sliderVal.roundToInt()} / ${range.last}" +
                    if (!isDragging && status.motorSpeedRpm != null) " (${status.motorSpeedRpm} RPM)" else "",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Slider(
                value = sliderVal,
                onValueChange = {
                  isDragging = true
                  sliderVal = it
                },
                onValueChangeFinished = {
                  isDragging = false
                  onFavoriteLevelChanged(sliderVal.roundToInt())
                },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first - 1).coerceAtLeast(0),
              )
            }
          } else if (status.spec.supportsFavoriteRpm) {
            val range = status.spec.favoriteRpmRange
            var sliderRpm by remember(status.favoriteRpm) {
              mutableFloatStateOf((status.favoriteRpm ?: 1000).coerceIn(range).toFloat())
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "Fixed Fan Speed",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "${((sliderRpm.roundToInt() + 5) / 10) * 10} RPM",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Slider(
                value = sliderRpm,
                onValueChange = { sliderRpm = it },
                onValueChangeFinished = {
                  val snapped = ((sliderRpm.roundToInt() + 5) / 10) * 10
                  onFavoriteRpmChanged(snapped)
                },
                valueRange = range.first.toFloat()..range.last.toFloat(),
              )
            }
          }
        }

        !smartAutoEnabled && status.isOn && status.mode == PurifierMode.AUTO -> {
          Text(
            text = "Built-in Mi Auto sensor curve active (ramps noticeably above 75 μg/m³).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        !smartAutoEnabled && status.isOn && status.mode == PurifierMode.SLEEP -> {
          Text(
            text = "Whisper-quiet Sleep mode active.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun ModePillChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  centered: Boolean = false,
) {
  Surface(
    onClick = onClick,
    modifier = modifier,
    shape = RoundedCornerShape(10.dp),
    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = if (centered) Arrangement.Center else Arrangement.spacedBy(3.dp),
    ) {
      if (selected) {
        Icon(
          imageVector = Icons.Outlined.Check,
          contentDescription = null,
          modifier = Modifier.size(13.dp),
          tint = MaterialTheme.colorScheme.onPrimary,
        )
        if (centered) {
          Spacer(modifier = Modifier.width(3.dp))
        }
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
      )
    }
  }
}

@Composable
private fun DevicePreferencesCard(
  status: PurifierStatus,
  onLedBrightnessSelected: (LedBrightnessMode) -> Unit,
  onLedBrightnessLevelChanged: (Int) -> Unit,
  onBuzzerToggle: (Boolean) -> Unit,
  onChildLockToggle: (Boolean) -> Unit,
) {
  val props = status.spec.properties
  val hasBrightnessMode = props.containsKey(PurifierKey.LED_BRIGHTNESS)
  val hasBrightnessLevel = props.containsKey(PurifierKey.LED_BRIGHTNESS_LEVEL)
  val hasBuzzer = props.containsKey(PurifierKey.BUZZER) && status.buzzerOn != null
  val hasChildLock = props.containsKey(PurifierKey.CHILD_LOCK) && status.childLockOn != null

  if (!hasBrightnessMode && !hasBrightnessLevel && !hasBuzzer && !hasChildLock) return

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Device Options",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )

      if (hasBrightnessMode) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Outlined.LightMode,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Display Brightness", style = MaterialTheme.typography.bodyLarge)
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            LedBrightnessMode.entries.forEach { mode ->
              ModePillChip(
                label = mode.label,
                selected = status.ledBrightness == mode,
                onClick = { onLedBrightnessSelected(mode) },
                modifier = Modifier.weight(1f),
                centered = true,
              )
            }
          }
        }
      } else if (hasBrightnessLevel) {
        var level by remember(status.ledBrightnessLevel) {
          mutableFloatStateOf((status.ledBrightnessLevel ?: 4).coerceIn(0, 8).toFloat())
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Display Brightness", style = MaterialTheme.typography.bodyLarge)
            Text(
              text = "${level.roundToInt()} / 8",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = level,
            onValueChange = { level = it },
            onValueChangeFinished = { onLedBrightnessLevelChanged(level.roundToInt()) },
            valueRange = 0f..8f,
            steps = 7,
          )
        }
      }

      if (hasBuzzer) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ToggleRow(
          icon = Icons.Outlined.NotificationsActive,
          title = "Buzzer Sounds",
          subtitle = "Chime on button presses",
          checked = status.buzzerOn == true,
          onCheckedChange = onBuzzerToggle,
        )
      }

      if (hasChildLock) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ToggleRow(
          icon = Icons.Outlined.Lock,
          title = "Child Lock",
          subtitle = "Disable physical touch buttons on purifier",
          checked = status.childLockOn == true,
          onCheckedChange = onChildLockToggle,
        )
      }
    }
  }
}

@Composable
private fun ToggleRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Column {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun DashboardConnectedPreview() {
  val spec = PurifierProfiles.forModel("zhimi.airpurifier.mb3")
  val bands = AirQualityBands.defaultKeepUnder50()
  MiPurifierTheme {
    DashboardScreen(
      state = PurifierRepoState(
        config = PurifierConfig(
          ip = "192.168.1.4",
          token = "0123456789abcdef0123456789abcdef",
          nickname = "Mi Air Purifier 3",
          profilePreference = ProfilePreference.AUTO,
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
          stationName = "Sector 51 Monitoring Station",
          distanceKm = 1.8,
          isPhysicalStation = true,
          outdoorPm25 = 110.0,
          observedAt = "2026-12-06 12:30:00",
          fetchedAtEpochMs = 0L,
        ),
        smartAutoEvaluation = CurveEvaluator.evaluate(38.0, bands),
        status = PurifierStatus(
          modelId = "zhimi.airpurifier.mb3",
          firmwareVersion = "2.0.5",
          spec = spec,
          isOn = true,
          mode = PurifierMode.FAVORITE,
          fanLevel = 2,
          favoriteLevel = 12,
          favoriteRpm = 1940,
          motorSpeedRpm = 1800,
          pm25 = 38,
          humidityPercent = 74,
          temperatureC = 22.4f,
          filterLifePercent = 93,
          filterHoursUsed = 410,
          buzzerOn = false,
          ledOn = true,
          ledBrightness = LedBrightnessMode.DIM,
          ledBrightnessLevel = null,
          childLockOn = false,
          lastUpdatedEpochMs = 0L,
        ),
      ),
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
