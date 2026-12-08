package com.sahil.mipurifier.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sahil.mipurifier.MainActivity
import com.sahil.mipurifier.PurifierAppGraph
import com.sahil.mipurifier.R
import com.sahil.mipurifier.data.DeviceLocationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service active only when Smart (<50) mode is enabled and Wi-Fi background control is on.
 */
class SmartAutoService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var loopJob: Job? = null

  override fun onCreate() {
    super.onCreate()
    ensureChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopSelf()
      return START_NOT_STICKY
    }

    val repoState = PurifierAppGraph.repository(this).state.value
    val initialMsg = if (repoState.status?.pm25 != null && repoState.smartAutoEvaluation != null) {
      "Room PM2.5: ${repoState.status.pm25} μg/m³ · ${repoState.smartAutoEvaluation.band.label} · Lvl ${repoState.smartAutoEvaluation.targetLevel}"
    } else {
      "Smart (<50) monitoring over home Wi-Fi"
    }
    val notification = buildNotification(initialMsg)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    startLoop()
    return START_STICKY
  }

  private fun startLoop() {
    if (loopJob?.isActive == true) return
    val repo = PurifierAppGraph.repository(this)
    val cloudManager = PurifierAppGraph.cloudSessionManager(this)
    loopJob = serviceScope.launch {
      while (isActive) {
        val cfg = repo.state.value.config
        if (!cfg.isConfigured || !cfg.smartAutoEnabled || !cfg.smartAutoBackgroundOnWifi) {
          stopSelf()
          break
        }
        val onWifi = DeviceLocationProvider.isWifiConnected(this@SmartAutoService) && cfg.hasLocalCredentials
        val onCloud = cfg.smartAutoAllowCloud && cfg.hasCloudDevice && cloudManager.isSignedInAndUsable()
        if (!onWifi && !onCloud) {
          updateNotification("Paused · Waiting for home Wi-Fi")
        } else {
          repo.refreshOnce(showSpinner = false)
          val s = repo.state.value.status
          if (s != null && !s.isOn) {
            stopSelf()
            break
          }
          val eval = repo.state.value.smartAutoEvaluation
          val msg = if (s?.pm25 != null && eval != null) {
            "Room PM2.5: ${s.pm25} μg/m³ · ${eval.band.label} · Lvl ${eval.targetLevel}"
          } else {
            "Smart (<50) monitoring active"
          }
          updateNotification(msg)
        }
        delay(POLL_INTERVAL_MS)
      }
    }
  }

  override fun onDestroy() {
    loopJob?.cancel()
    serviceScope.cancel()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun ensureChannel() {
    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        "Smart (<50) Fan Control",
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Keeps Smart (<50) PM2.5 curve active while on home Wi-Fi"
        setShowBadge(false)
      }
      mgr.createNotificationChannel(channel)
    }
  }

  private fun updateNotification(contentText: String) {
    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    mgr.notify(NOTIFICATION_ID, buildNotification(contentText))
  }

  private fun buildNotification(contentText: String): Notification {
    val openIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val stopIntent = PendingIntent.getService(
      this,
      1,
      Intent(this, SmartAutoService::class.java).setAction(ACTION_STOP),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_stat_purifier)
      .setContentTitle("Mi Purifier · Smart (<50)")
      .setContentText(contentText)
      .setContentIntent(openIntent)
      .setOngoing(true)
      .setSilent(true)
      .addAction(0, "Pause", stopIntent)
      .build()
  }

  companion object {
    private const val CHANNEL_ID = "smart_auto_channel"
    private const val NOTIFICATION_ID = 3001
    private const val POLL_INTERVAL_MS = 10_000L
    private const val ACTION_STOP = "com.sahil.mipurifier.action.STOP_SMART_AUTO"

    fun start(context: Context) {
      val intent = Intent(context, SmartAutoService::class.java)
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, SmartAutoService::class.java))
    }
  }
}
