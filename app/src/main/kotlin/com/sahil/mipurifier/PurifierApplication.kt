package com.sahil.mipurifier

import android.app.Application
import android.content.Context
import com.sahil.mipurifier.data.DeviceLocationProvider
import com.sahil.mipurifier.data.HttpOutdoorAqiClient
import com.sahil.mipurifier.data.PurifierRepository
import com.sahil.mipurifier.data.SharedPreferencesPurifierConfigStore
import com.sahil.mipurifier.data.SmartAutoController
import com.sahil.mipurifier.protocol.AirPurifierClient
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.protocol.MiioUdpTransport
import com.sahil.mipurifier.service.SmartAutoService
import com.sahil.mipurifier.widget.PurifierWidgetProvider

class PurifierApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    PurifierAppGraph.init(this)
  }
}

/**
 * Shared dependency container so MainActivity, SmartAutoService, and PurifierWidgetProvider
 * operate on the same repository, curve decision state, and config store.
 */
object PurifierAppGraph {
  @Volatile
  private var repositoryInstance: PurifierRepository? = null

  @Volatile
  private var outdoorClientInstance: HttpOutdoorAqiClient? = null

  fun init(context: Context): PurifierRepository {
    repositoryInstance?.let { return it }
    synchronized(this) {
      repositoryInstance?.let { return it }
      val appCtx = context.applicationContext
      val transport = MiioUdpTransport(appContext = appCtx)
      val client = AirPurifierClient(transport = transport)
      val store = SharedPreferencesPurifierConfigStore(context = appCtx)
      val outdoor = HttpOutdoorAqiClient()
      outdoorClientInstance = outdoor

      val controller = object : SmartAutoController {
        override fun startService() {
          SmartAutoService.start(appCtx)
        }

        override fun stopService() {
          SmartAutoService.stop(appCtx)
        }

        override fun isOnWifi(): Boolean = DeviceLocationProvider.isWifiConnected(appCtx)

        override fun onStatusChanged(status: PurifierStatus?) {
          val cachedOutdoor = repositoryInstance?.state?.value?.outdoorAqi ?: store.loadCachedOutdoorAqi()
          PurifierWidgetProvider.updateAll(appCtx, status, cachedOutdoor, store.load().smartAutoEnabled)
        }

        override fun onOutdoorAqiChanged(
          status: PurifierStatus?,
          outdoorAqi: com.sahil.mipurifier.data.OutdoorAqiReading?,
        ) {
          PurifierWidgetProvider.updateAll(appCtx, status, outdoorAqi, store.load().smartAutoEnabled)
        }
      }

      return PurifierRepository(
        client = client,
        configStore = store,
        outdoorClient = outdoor,
        smartAutoController = controller,
      ).also {
        repositoryInstance = it
      }
    }
  }

  fun repository(context: Context): PurifierRepository = init(context)
}
