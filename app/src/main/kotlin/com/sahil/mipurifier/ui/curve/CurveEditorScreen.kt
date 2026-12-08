package com.sahil.mipurifier.ui.curve

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sahil.mipurifier.protocol.AqiBandId
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.CurveBandSetting
import com.sahil.mipurifier.protocol.CurveEvaluator
import com.sahil.mipurifier.ui.theme.BandSurfacePalette
import com.sahil.mipurifier.ui.theme.LocalIsDarkTheme
import com.sahil.mipurifier.ui.theme.MiPurifierTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurveEditorScreen(
  bands: List<CurveBandSetting>,
  backgroundOnWifi: Boolean,
  currentRoomPm25: Int?,
  onBack: () -> Unit,
  onSaveSettings: (bands: List<CurveBandSetting>, backgroundOnWifi: Boolean) -> Unit,
  modifier: Modifier = Modifier,
  allowCloudBackground: Boolean = false,
  showCloudBackgroundOption: Boolean = false,
  onSaveCloudBackground: (Boolean) -> Unit = {},
) {
  val context = LocalContext.current
  val notifLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ ->
    onSaveSettings(bands, true)
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      TopAppBar(
        title = { Text("Smart (<50) Curve") },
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
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      CurveChartCard(bands = bands, currentRoomPm25 = currentRoomPm25)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        FilledTonalButton(
          onClick = { onSaveSettings(AirQualityBands.defaultKeepUnder50(), backgroundOnWifi) },
          modifier = Modifier.weight(1f),
        ) {
          Text("Reset <50 Default")
        }
        OutlinedButton(
          onClick = { onSaveSettings(AirQualityBands.balancedEpa(), backgroundOnWifi) },
          modifier = Modifier.weight(1f),
        ) {
          Text("Balanced EPA")
        }
      }

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Run in background on home Wi-Fi",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Active only while Smart (<50) is selected · 0% battery drain otherwise",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = backgroundOnWifi,
              onCheckedChange = { enable ->
                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                  ) == PackageManager.PERMISSION_GRANTED
                  if (!granted) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return@Switch
                  }
                }
                onSaveSettings(bands, enable)
              },
            )
          }

          if (backgroundOnWifi && showCloudBackgroundOption) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                  text = "Also run remotely over Xiaomi Cloud",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.Medium,
                )
                Text(
                  text = "Keeps Smart (<50) active away from home (uses mobile data)",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = allowCloudBackground,
                onCheckedChange = onSaveCloudBackground,
              )
            }
          }
        }
      }

      val activeBandId = currentRoomPm25?.let { AirQualityBands.forPm25(it.toDouble()).id }
      bands.forEachIndexed { index, setting ->
        val meta = AirQualityBands.ALL.first { it.id == setting.bandId }
        BandEditorCard(
          meta = meta,
          isActive = meta.id == activeBandId,
          setting = setting,
          onUpdate = { updated ->
            val next = bands.toMutableList()
            next[index] = updated
            onSaveSettings(next, backgroundOnWifi)
          },
        )
      }

      Spacer(modifier = Modifier.height(16.dp))
    }
  }
}

@Composable
private fun CurveChartCard(
  bands: List<CurveBandSetting>,
  currentRoomPm25: Int?,
) {
  val liveEval = currentRoomPm25?.let { CurveEvaluator.evaluate(it.toDouble(), bands) }
  val lineColor = MaterialTheme.colorScheme.onSurface
  val gridColor = MaterialTheme.colorScheme.outlineVariant

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "PM2.5 → Fan Speed (0–14)",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Text(
          text = if (liveEval != null) {
            "$currentRoomPm25 μg/m³ → Lvl ${liveEval.targetLevel}"
          } else {
            "Hysteresis ±3 · 30s hold"
          },
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(140.dp),
      ) {
        val maxPm = 280f
        val xOf: (Double) -> Float = { pm ->
          ((pm.toFloat().coerceIn(0f, maxPm)) / maxPm) * size.width
        }
        val yOf: (Int) -> Float = { lvl ->
          size.height - (lvl.coerceIn(0, 14) / 14f) * size.height
        }

        for (meta in AirQualityBands.ALL) {
          val x1 = xOf(meta.pmMin)
          val x2 = xOf(if (meta.id == AqiBandId.HAZARDOUS) 280.0 else meta.pmMax)
          drawRect(
            color = Color(meta.accentColorHex).copy(alpha = 0.24f),
            topLeft = Offset(x1, 0f),
            size = Size((x2 - x1).coerceAtLeast(1f), size.height),
          )
        }

        listOf(0, 5, 10, 14).forEach { lvl ->
          val y = yOf(lvl)
          drawLine(
            color = gridColor.copy(alpha = 0.5f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.dp.toPx(),
          )
        }

        // 50 ug/m3 target ceiling marker
        val x50 = xOf(CurveEvaluator.TARGET_CEILING_PM25)
        drawLine(
          color = Color(0xFFE86869),
          start = Offset(x50, 0f),
          end = Offset(x50, size.height),
          strokeWidth = 1.5.dp.toPx(),
          pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
        )

        val path = Path()
        var started = false
        for (setting in bands) {
          val meta = AirQualityBands.ALL.first { it.id == setting.bandId }
          val xStart = xOf(meta.pmMin)
          val yStart = yOf(setting.minLevel)
          val endPm = if (meta.id == AqiBandId.SENSITIVE_GROUPS && setting.maxLevel == 14) {
            CurveEvaluator.TARGET_CEILING_PM25
          } else if (meta.id == AqiBandId.HAZARDOUS) {
            280.0
          } else {
            meta.pmMax
          }
          val xEnd = xOf(endPm)
          val yEnd = yOf(setting.maxLevel)

          if (!started) {
            path.moveTo(xStart, yStart)
            started = true
          } else {
            path.lineTo(xStart, yStart)
          }
          path.lineTo(xEnd, yEnd)
          if (meta.id == AqiBandId.SENSITIVE_GROUPS && endPm < meta.pmMax) {
            path.lineTo(xOf(meta.pmMax), yEnd)
          }
        }
        drawPath(
          path = path,
          color = lineColor,
          style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        if (currentRoomPm25 != null && liveEval != null) {
          val cx = xOf(currentRoomPm25.toDouble())
          val cy = yOf(liveEval.targetLevel)
          drawCircle(color = Color.White, radius = 6.dp.toPx(), center = Offset(cx, cy))
          drawCircle(
            color = Color(liveEval.band.accentColorHex),
            radius = 4.5.dp.toPx(),
            center = Offset(cx, cy),
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("▲ 50 limit", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE86869), fontWeight = FontWeight.SemiBold)
        Text("150", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("250+", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun BandEditorCard(
  meta: com.sahil.mipurifier.protocol.AqiBandMeta,
  isActive: Boolean,
  setting: CurveBandSetting,
  onUpdate: (CurveBandSetting) -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  val tokens = BandSurfacePalette.resolve(meta, isOn = true, darkTheme = isDark)
  val accentColor = tokens.accent
  val cardBg = if (isActive) tokens.bg else MaterialTheme.colorScheme.surfaceContainerLow
  val cardBorder = if (isActive) tokens.border else MaterialTheme.colorScheme.outlineVariant
  val titleInk = if (isActive) tokens.ink else MaterialTheme.colorScheme.onSurface
  val subInk = if (isActive) tokens.subInk else MaterialTheme.colorScheme.onSurfaceVariant

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = cardBg),
    border = BorderStroke(1.dp, cardBorder),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier = Modifier
              .size(12.dp)
              .clip(CircleShape)
              .background(accentColor),
          )
          Text(
            text = "${meta.label} (${meta.pmRangeLabel} μg/m³)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = titleInk,
          )
        }
        Text(
          text = if (setting.minLevel == setting.maxLevel) {
            "Lvl ${setting.minLevel}"
          } else {
            "Lvl ${setting.minLevel}–${setting.maxLevel}"
          },
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = titleInk,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Min: ${setting.minLevel}",
            style = MaterialTheme.typography.labelSmall,
            color = subInk,
          )
          Slider(
            value = setting.minLevel.toFloat(),
            onValueChange = { raw ->
              val v = raw.roundToInt().coerceIn(0, 14)
              onUpdate(setting.copy(minLevel = v, maxLevel = maxOf(v, setting.maxLevel)))
            },
            valueRange = 0f..14f,
            steps = 13,
            colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor),
          )
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Max: ${setting.maxLevel}",
            style = MaterialTheme.typography.labelSmall,
            color = subInk,
          )
          Slider(
            value = setting.maxLevel.toFloat(),
            onValueChange = { raw ->
              val v = raw.roundToInt().coerceIn(0, 14)
              onUpdate(setting.copy(minLevel = minOf(v, setting.minLevel), maxLevel = v))
            },
            valueRange = 0f..14f,
            steps = 13,
            colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor),
          )
        }
      }
    }
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun CurveEditorPreview() {
  MiPurifierTheme {
    CurveEditorScreen(
      bands = AirQualityBands.defaultKeepUnder50(),
      backgroundOnWifi = true,
      currentRoomPm25 = 38,
      onBack = {},
      onSaveSettings = { _, _ -> },
    )
  }
}
