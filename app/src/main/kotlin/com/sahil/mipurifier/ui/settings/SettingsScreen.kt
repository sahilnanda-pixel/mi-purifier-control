package com.sahil.mipurifier.ui.settings

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sahil.mipurifier.data.CitySearchResult
import com.sahil.mipurifier.data.DeviceLocationProvider
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.DiscoveredDevice
import com.sahil.mipurifier.protocol.ProfilePreference
import com.sahil.mipurifier.ui.SettingsUiState
import com.sahil.mipurifier.ui.theme.BandSurfacePalette
import com.sahil.mipurifier.ui.theme.LocalIsDarkTheme
import com.sahil.mipurifier.ui.theme.MiPurifierTheme
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  uiState: SettingsUiState,
  onBack: () -> Unit,
  onScanLan: () -> Unit,
  onSelectDiscovered: (DiscoveredDevice) -> Unit,
  onIpChange: (String) -> Unit,
  onTokenChange: (String) -> Unit,
  onNicknameChange: (String) -> Unit,
  onProfileChange: (ProfilePreference) -> Unit,
  onTestAndSave: () -> Unit,
  onSaveWithoutTesting: () -> Unit,
  onCityQueryChange: (String) -> Unit,
  onSearchCities: () -> Unit,
  onSelectCity: (CitySearchResult) -> Unit,
  onWaqiTokenChange: (String) -> Unit,
  onTestStation: () -> Unit,
  onStartLocationResolve: () -> Unit,
  onLocationResolved: (lat: Double, lon: Double, label: String) -> Unit,
  onLocationError: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var showToken by remember { mutableStateOf(false) }
  var showWaqiKey by remember { mutableStateOf(false) }
  val context = LocalContext.current
  val uriHandler = LocalUriHandler.current
  val coroutineScope = rememberCoroutineScope()

  val resolveCurrentLocation = {
    onStartLocationResolve()
    coroutineScope.launch {
      DeviceLocationProvider.getCurrentCoarseLocation(context).fold(
        onSuccess = { coords ->
          onLocationResolved(coords.latitude, coords.longitude, coords.label)
        },
        onFailure = { ex ->
          onLocationError(ex.message ?: "Unable to get current location")
        },
      )
    }
  }

  val locationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      resolveCurrentLocation()
    } else {
      onLocationError("Location permission denied. You can still search your city below.")
    }
  }

  val cleanedTokenLen = remember(uiState.token) {
    uiState.token.trim().replace(":", "").replace("-", "").replace(" ", "").length
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      TopAppBar(
        title = { Text("Purifier & AQI Setup") },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "1. Find Purifier on Wi-Fi",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Make sure your Pixel 8 is connected to the same home Wi-Fi as your Mi Air Purifier 3.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = onScanLan,
            enabled = !uiState.isScanning,
          ) {
            if (uiState.isScanning) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text("Scanning Wi-Fi…")
            } else {
              Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Scan Home Wi-Fi")
            }
          }

          uiState.scanMessage?.let { msg ->
            Text(
              text = msg,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          uiState.discoveredDevices.forEach { device ->
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectDiscovered(device) },
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text(
                  text = device.ip,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Device ID: ${device.deviceIdHex}" +
                    if (device.tokenHexIfExposed != null) " · Token exposed!" else "",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          }
        }
      }

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "2. Purifier Connection & Token",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )

          OutlinedTextField(
            value = uiState.nickname,
            onValueChange = onNicknameChange,
            label = { Text("Display Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          OutlinedTextField(
            value = uiState.ip,
            onValueChange = onIpChange,
            label = { Text("Local IP Address") },
            placeholder = { Text("192.168.1.4") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
          )

          OutlinedTextField(
            value = uiState.token,
            onValueChange = onTokenChange,
            label = { Text("32-Char Hex Device Token") },
            placeholder = { Text("0123456789abcdef0123456789abcdef") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
              capitalization = KeyboardCapitalization.None,
              autoCorrectEnabled = false,
              keyboardType = KeyboardType.Ascii,
            ),
            trailingIcon = {
              IconButton(onClick = { showToken = !showToken }) {
                Icon(
                  imageVector = if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                  contentDescription = if (showToken) "Hide token" else "Show token",
                )
              }
            },
            supportingText = { Text("$cleanedTokenLen / 32 hex characters") },
            modifier = Modifier.fillMaxWidth(),
          )

          Text(text = "Model Profile", style = MaterialTheme.typography.labelLarge)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ProfilePreference.entries.forEach { pref ->
              FilterChip(
                selected = uiState.profilePreference == pref,
                onClick = { onProfileChange(pref) },
                label = { Text(pref.label) },
              )
            }
          }

          uiState.testResultMessage?.let { okMsg ->
            SuccessBanner(okMsg)
          }

          uiState.testErrorMessage?.let { errMsg ->
            ErrorBox(errMsg)
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Button(
              onClick = onTestAndSave,
              enabled = !uiState.isTesting,
              modifier = Modifier.weight(1f),
            ) {
              if (uiState.isTesting) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
              }
              Text("Test & Save")
            }

            TextButton(onClick = onSaveWithoutTesting, enabled = !uiState.isTesting) {
              Text("Save Only")
            }
          }
        }
      }

      // 3. Nearest Monitoring Station (WAQI)
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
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
            Text(
              text = "3. Nearest Outdoor Station (WAQI)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            TextButton(
              onClick = { uriHandler.openUri("https://aqicn.org/data-platform/token/") },
            ) {
              Text("Get Free Key")
              Spacer(modifier = Modifier.width(4.dp))
              Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
            }
          }

          Text(
            text = "1. Tap Use Current Location at home (or search your city).\n" +
              "2. Tap Get Free Key → enter email → copy the token from email and tap Paste below.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Button(
            onClick = {
              if (DeviceLocationProvider.hasCoarseLocationPermission(context)) {
                resolveCurrentLocation()
              } else {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
              }
            },
            enabled = !uiState.isResolvingLocation,
            modifier = Modifier.fillMaxWidth(),
          ) {
            if (uiState.isResolvingLocation) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text("Getting Location…")
            } else {
              Icon(Icons.Outlined.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Use Current Location")
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = uiState.cityQuery,
              onValueChange = onCityQueryChange,
              label = { Text("Or search city / area") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedButton(
              onClick = onSearchCities,
              enabled = !uiState.isSearchingCity && uiState.cityQuery.isNotBlank(),
            ) {
              if (uiState.isSearchingCity) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              } else {
                Text("Search")
              }
            }
          }

          uiState.cityResults.forEach { city ->
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectCity(city) },
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
              Text(
                text = city.displayLabel,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
              )
            }
          }

          if (uiState.latitude != null && uiState.longitude != null) {
            val coordsText = String.format(
              Locale.US,
              "Saved: %.4f, %.4f (%s)",
              uiState.latitude,
              uiState.longitude,
              uiState.locationLabel.ifBlank { "Home" },
            )
            Text(
              text = coordsText,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = uiState.waqiToken,
              onValueChange = onWaqiTokenChange,
              label = { Text("WAQI Personal Key (optional)") },
              placeholder = { Text("Leave blank for area estimate") },
              singleLine = true,
              visualTransformation = if (showWaqiKey) VisualTransformation.None else PasswordVisualTransformation(),
              trailingIcon = {
                IconButton(onClick = { showWaqiKey = !showWaqiKey }) {
                  Icon(
                    imageVector = if (showWaqiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                  )
                }
              },
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = {
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cb?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                if (!clip.isNullOrEmpty()) {
                  onWaqiTokenChange(clip)
                }
              },
            ) {
              Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste WAQI key")
            }
          }

          OutlinedButton(
            onClick = onTestStation,
            enabled = !uiState.isTestingStation,
            modifier = Modifier.fillMaxWidth(),
          ) {
            if (uiState.isTestingStation) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
            }
            Text("Test & Save Station")
          }

          uiState.stationSuccessMessage?.let { SuccessBanner(it) }
          uiState.stationErrorMessage?.let { ErrorBox(it) }
        }
      }

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "How to get your 32-char Purifier Token",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "1. On macOS / Linux, run: ./tools/extract_token.sh\n" +
              "   (On Windows, run Xiaomi Cloud Tokens Extractor.)\n" +
              "2. Enter 'q' and scan the QR code in Xiaomi Home (Profile -> Scan).\n" +
              "3. Paste the local IP and 32-char TOKEN above and tap Test & Save.",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          )
        }
      }

      Spacer(modifier = Modifier.height(16.dp))
    }
  }
}

@Composable
private fun SuccessBanner(text: String) {
  val tokens = BandSurfacePalette.resolve(
    band = AirQualityBands.ALL.first(),
    isOn = true,
    darkTheme = LocalIsDarkTheme.current,
  )
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = tokens.bg,
    border = BorderStroke(1.dp, tokens.border),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = tokens.accent)
      Text(text, color = tokens.ink, style = MaterialTheme.typography.bodySmall)
    }
  }
}

@Composable
private fun ErrorBox(text: String) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(
      text = text,
      modifier = Modifier.padding(12.dp),
      color = MaterialTheme.colorScheme.onErrorContainer,
      style = MaterialTheme.typography.bodySmall,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun SettingsScreenPreview() {
  MiPurifierTheme {
    SettingsScreen(
      uiState = SettingsUiState(
        ip = "192.168.1.4",
        token = "0123456789abcdef0123456789abcdef",
        latitude = 28.4595,
        longitude = 77.0266,
        locationLabel = "Gurugram",
        stationSuccessMessage = "Found: Sector 51 Station (1.8 km) · AQI 182",
      ),
      onBack = {},
      onScanLan = {},
      onSelectDiscovered = {},
      onIpChange = {},
      onTokenChange = {},
      onNicknameChange = {},
      onProfileChange = {},
      onTestAndSave = {},
      onSaveWithoutTesting = {},
      onCityQueryChange = {},
      onSearchCities = {},
      onSelectCity = {},
      onWaqiTokenChange = {},
      onTestStation = {},
      onStartLocationResolve = {},
      onLocationResolved = { _, _, _ -> },
      onLocationError = {},
    )
  }
}
