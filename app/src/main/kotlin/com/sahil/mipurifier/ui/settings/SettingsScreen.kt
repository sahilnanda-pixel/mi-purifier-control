package com.sahil.mipurifier.ui.settings

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.sahil.mipurifier.protocol.CloudAuthState
import com.sahil.mipurifier.protocol.CloudDeviceSummary
import com.sahil.mipurifier.protocol.CloudQrChallenge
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
  onSelectCloudServer: (String) -> Unit = {},
  onStartCloudLogin: () -> Unit = {},
  onCancelCloudLogin: () -> Unit = {},
  onRefreshCloudDevices: () -> Unit = {},
  onSelectCloudDevice: (CloudDeviceSummary) -> Unit = {},
  onCloudEnabledChange: (Boolean) -> Unit = {},
  onClearCloudLink: () -> Unit = {},
  onSignOutCloud: () -> Unit = {},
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
      XiaomiCloudCard(
        uiState = uiState,
        onSelectServer = onSelectCloudServer,
        onStartLogin = onStartCloudLogin,
        onCancelLogin = onCancelCloudLogin,
        onRefreshDevices = onRefreshCloudDevices,
        onSelectDevice = onSelectCloudDevice,
        onCloudEnabledChange = onCloudEnabledChange,
        onClearLink = onClearCloudLink,
        onSignOut = onSignOutCloud,
      )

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
            text = "2. Find Purifier on Wi-Fi",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Make sure your phone is connected to the same home Wi-Fi as your Mi Air Purifier.",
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
            text = "3. Purifier Connection & Token",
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
              text = "4. Nearest Outdoor Station (WAQI)",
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
            text = "Manual Token Guide (optional)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Tip: Signing in to Xiaomi Cloud in Step 1 auto-fills your IP, token, and Cloud Device ID.\n" +
              "For local-only setup without signing in:\n" +
              "1. On macOS / Linux, run: ./tools/extract_token.sh\n" +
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun XiaomiCloudCard(
  uiState: SettingsUiState,
  onSelectServer: (String) -> Unit,
  onStartLogin: () -> Unit,
  onCancelLogin: () -> Unit,
  onRefreshDevices: () -> Unit,
  onSelectDevice: (CloudDeviceSummary) -> Unit,
  onCloudEnabledChange: (Boolean) -> Unit,
  onClearLink: () -> Unit,
  onSignOut: () -> Unit,
) {
  val uriHandler = LocalUriHandler.current
  val serverOptions = remember {
    listOf(
      "auto" to "Auto",
      "in" to "India (in)",
      "sg" to "SG",
      "de" to "EU (de)",
      "us" to "US",
      "cn" to "CN",
      "ru" to "RU",
      "tw" to "TW",
      "i2" to "I2",
    )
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
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          Icons.Outlined.Cloud,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Text(
          text = "1. Remote Control (Xiaomi Cloud)",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
        )
      }

      Text(
        text = "Optional: Sign in once to control your purifier away from home Wi-Fi and auto-fill its IP, 32-char token, and Cloud ID. Credentials are encrypted with Android Keystore.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      when (val auth = uiState.cloudAuthState) {
        is CloudAuthState.SignedOut -> {
          CloudServerSelector(
            options = serverOptions,
            selected = uiState.cloudSelectedServer,
            onSelect = onSelectServer,
          )
          if (uiState.cloudQrChallenge == null) {
            Button(
              onClick = onStartLogin,
              enabled = !uiState.isStartingCloudLogin,
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (uiState.isStartingCloudLogin) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Starting Xiaomi Sign-In…")
              } else {
                Text("Sign in with Xiaomi Account")
              }
            }
          }
        }

        is CloudAuthState.SignedIn -> {
          if (auth.needsReauth) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = auth.errorMessage ?: "Xiaomi Cloud session expired — please sign in again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
                if (uiState.cloudQrChallenge == null) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                      onClick = onStartLogin,
                      enabled = !uiState.isStartingCloudLogin,
                    ) {
                      Text("Sign in again")
                    }
                    TextButton(onClick = onSignOut) {
                      Text("Sign out")
                    }
                  }
                }
              }
            }
          } else {
            val regionLabel = auth.country.takeIf { it.isNotBlank() }?.uppercase() ?: "AUTO"
            SuccessBanner("Signed in · Account ${auth.userId} ($regionLabel)")
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedButton(
                onClick = onRefreshDevices,
                enabled = !uiState.isLoadingCloudDevices,
                modifier = Modifier.weight(1f),
              ) {
                if (uiState.isLoadingCloudDevices) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Loading…")
                } else {
                  Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Refresh Cloud Devices")
                }
              }
              TextButton(onClick = onSignOut) {
                Text("Sign Out")
              }
            }
          }
        }
      }

      uiState.cloudQrChallenge?.let { challenge ->
        QrLoginPromptCard(
          challenge = challenge,
          isWaiting = uiState.isWaitingCloudApproval,
          onOpenInBrowser = { uriHandler.openUri(challenge.loginUrl) },
          onCancel = onCancelLogin,
        )
      }

      uiState.cloudStatusMessage?.let { msg ->
        Text(
          text = msg,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      uiState.cloudErrorMessage?.let { err ->
        ErrorBox(err)
      }

      if (uiState.cloudDevices.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Tap your purifier to link Cloud + Local IP/Token:",
            style = MaterialTheme.typography.labelLarge,
          )
          uiState.cloudDevices.forEach { device ->
            CloudDeviceRow(
              device = device,
              selected = device.did == uiState.cloudDeviceId,
              onClick = { onSelectDevice(device) },
            )
          }
        }
      }

      if (uiState.cloudDeviceId.isNotBlank()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
              text = "Use Xiaomi Cloud away from home",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium,
            )
            Text(
              text = "Linked DID: ${uiState.cloudDeviceId} (${uiState.cloudRegion.uppercase()})",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = uiState.cloudEnabled,
            onCheckedChange = onCloudEnabledChange,
          )
        }
        TextButton(onClick = onClearLink) {
          Text("Clear Cloud Device Link")
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudServerSelector(
  options: List<Pair<String, String>>,
  selected: String,
  onSelect: (String) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(
      text = "Xiaomi Home Region",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      options.forEach { (code, label) ->
        FilterChip(
          selected = selected == code,
          onClick = { onSelect(code) },
          label = { Text(label) },
        )
      }
    }
  }
}

@Composable
private fun QrLoginPromptCard(
  challenge: CloudQrChallenge,
  isWaiting: Boolean,
  onOpenInBrowser: () -> Unit,
  onCancel: () -> Unit,
) {
  val qrBitmap = remember(challenge.qrImageBytes) {
    val bytes = challenge.qrImageBytes ?: return@remember null
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
  }

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "Approve Xiaomi Sign-In",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = "Open the sign-in page in your phone browser (recommended on one phone) or scan the QR code in Xiaomi Home on another device.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(
        onClick = onOpenInBrowser,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Open Xiaomi Sign-In in Browser")
        Spacer(modifier = Modifier.width(6.dp))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
      }
      if (qrBitmap != null) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = Color.White,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Image(
            bitmap = qrBitmap,
            contentDescription = "Xiaomi Sign-In QR Code",
            modifier = Modifier
              .padding(10.dp)
              .size(180.dp),
          )
        }
      }
      if (isWaiting) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Text(
            text = "Waiting for approval…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      TextButton(onClick = onCancel) {
        Text("Cancel")
      }
    }
  }
}

@Composable
private fun CloudDeviceRow(
  device: CloudDeviceSummary,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    color = if (selected) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.secondaryContainer
    },
    border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Box(
            modifier = Modifier
              .size(8.dp)
              .clip(CircleShape)
              .background(if (device.isOnline) Color(0xFF16A34A) else Color(0xFF9E9E9E)),
          )
          Text(
            text = device.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
          )
        }
        Text(
          text = buildString {
            append(device.model.ifBlank { "Xiaomi device" })
            append(" · ")
            append(device.server.uppercase())
            if (device.localIp.isNotBlank()) {
              append(" · ")
              append(device.localIp)
            }
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "DID: ${device.did}" + if (device.token.isNotBlank()) " · Token ready" else "",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (selected) {
        Icon(
          Icons.Outlined.CheckCircle,
          contentDescription = "Selected",
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
      }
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
