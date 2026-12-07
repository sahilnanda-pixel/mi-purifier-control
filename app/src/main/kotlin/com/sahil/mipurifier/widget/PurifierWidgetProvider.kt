package com.sahil.mipurifier.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.sahil.mipurifier.MainActivity
import com.sahil.mipurifier.PurifierAppGraph
import com.sahil.mipurifier.R
import com.sahil.mipurifier.data.OutdoorAqiReading
import com.sahil.mipurifier.protocol.AirQualityBands
import com.sahil.mipurifier.protocol.PurifierMode
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.ui.theme.BandSurfacePalette
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Compact 2x1 Pixel 8 Home Screen widget displaying live Room PM2.5, Outdoor PM2.5/AQI, and Power toggle.
 */
class PurifierWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    val repo = PurifierAppGraph.repository(context)
    val state = repo.state.value
    for (id in appWidgetIds) {
      appWidgetManager.updateAppWidget(
        id,
        buildRemoteViews(context, state.status, state.outdoorAqi, state.config.smartAutoEnabled),
      )
    }

    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
      try {
        repo.refreshOnce(showSpinner = false)
        val cfg = repo.state.value.config
        if (cfg.hasLocation) {
          val existing = repo.state.value.outdoorAqi
          val stale = existing == null || (System.currentTimeMillis() - existing.fetchedAtEpochMs) >= OUTDOOR_STALE_MS
          if (stale) {
            repo.refreshOutdoorAqi(force = false)
          }
        }
      } finally {
        pending.finish()
      }
    }
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    if (intent.action == ACTION_TOGGLE_POWER) {
      val pending = goAsync()
      val repo = PurifierAppGraph.repository(context)
      CoroutineScope(Dispatchers.IO).launch {
        try {
          repo.togglePowerFromWidget()
        } catch (_: Exception) {
          val state = repo.state.value
          updateAll(context, state.status, state.outdoorAqi, state.config.smartAutoEnabled)
        } finally {
          pending.finish()
        }
      }
    }
  }

  companion object {
    const val ACTION_TOGGLE_POWER = "com.sahil.mipurifier.widget.ACTION_TOGGLE_POWER"
    private const val OUTDOOR_STALE_MS = 15 * 60_000L

    fun updateAll(
      context: Context,
      status: PurifierStatus?,
      outdoorAqi: OutdoorAqiReading?,
      smartAutoEnabled: Boolean,
    ) {
      val manager = AppWidgetManager.getInstance(context)
      val component = ComponentName(context, PurifierWidgetProvider::class.java)
      val ids = manager.getAppWidgetIds(component)
      if (ids.isEmpty()) return
      val views = buildRemoteViews(context, status, outdoorAqi, smartAutoEnabled)
      for (id in ids) {
        manager.updateAppWidget(id, views)
      }
    }

    private fun buildRemoteViews(
      context: Context,
      status: PurifierStatus?,
      outdoorAqi: OutdoorAqiReading?,
      smartAutoEnabled: Boolean,
    ): RemoteViews {
      val views = RemoteViews(context.packageName, R.layout.widget_purifier)

      val openAppIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_root, openAppIntent)

      val toggleIntent = PendingIntent.getBroadcast(
        context,
        1,
        Intent(context, PurifierWidgetProvider::class.java).setAction(ACTION_TOGGLE_POWER),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_power_btn, toggleIntent)

      val pm = status?.pm25
      val isOn = status?.isOn == true
      val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
      val band = pm?.let { AirQualityBands.forPm25(it.toDouble()) }
      val tokens = BandSurfacePalette.resolve(band, isOn = isOn, darkTheme = isNight)

      val bgColor = tokens.bg.toArgb()
      val dotColor = tokens.accent.toArgb()
      val inkColor = tokens.ink.toArgb()
      val subInkColor = tokens.subInk.toArgb()
      val btnBgColor = tokens.btnBg.toArgb()
      val btnFgColor = tokens.btnFg.toArgb()

      views.setInt(R.id.widget_bg, "setColorFilter", bgColor)
      views.setInt(R.id.widget_dot, "setColorFilter", dotColor)
      views.setInt(R.id.widget_power_bg, "setColorFilter", btnBgColor)
      views.setInt(R.id.widget_power_icon, "setColorFilter", btnFgColor)

      val statusLine = when {
        status == null -> "Tap to set up"
        !isOn -> "Off · ${band?.label ?: "Standby"}"
        else -> band?.label ?: "Running"
      }
      val speedTag = when {
        status == null || !isOn -> ""
        smartAutoEnabled -> " · L${status.favoriteLevel ?: "-"}"
        status.mode == PurifierMode.FAN -> " · L${status.fanLevel ?: "-"}"
        status.mode == PurifierMode.FAVORITE -> " · L${status.favoriteLevel ?: "-"}"
        status.mode == PurifierMode.SLEEP -> " · Sleep"
        else -> " · Auto"
      }

      views.setTextViewText(R.id.widget_status_line, statusLine)
      views.setTextColor(R.id.widget_status_line, inkColor)

      views.setTextViewText(R.id.widget_pm_value, pm?.toString() ?: "--")
      views.setTextColor(R.id.widget_pm_value, inkColor)

      views.setTextViewText(R.id.widget_pm_unit, "μg/m³$speedTag")
      views.setTextColor(R.id.widget_pm_unit, subInkColor)

      if (outdoorAqi != null) {
        val outBand = AirQualityBands.forAqi(outdoorAqi.aqi)
        val outDotColor = BandSurfacePalette.resolve(outBand, isOn = true, darkTheme = isNight).accent.toArgb()
        val outPmText = outdoorAqi.outdoorPm25?.roundToInt()?.toString() ?: "--"
        views.setViewVisibility(R.id.widget_outdoor_row, View.VISIBLE)
        views.setInt(R.id.widget_outdoor_dot, "setColorFilter", outDotColor)
        views.setTextViewText(R.id.widget_outdoor_text, "Out $outPmText μg/m³ · AQI ${outdoorAqi.aqi}")
        views.setTextColor(R.id.widget_outdoor_text, subInkColor)
      } else {
        views.setViewVisibility(R.id.widget_outdoor_row, View.GONE)
      }

      return views
    }
  }
}
