package com.sahil.mipurifier

import android.app.Application
import android.content.Context
import com.sahil.mipurifier.data.DeviceLocationProvider
import com.sahil.mipurifier.data.EncryptedCloudSessionStore
import com.sahil.mipurifier.data.HttpOutdoorAqiClient
import com.sahil.mipurifier.data.PurifierRepository
import com.sahil.mipurifier.data.SharedPreferencesPurifierConfigStore
import com.sahil.mipurifier.data.SmartAutoController
import com.sahil.mipurifier.protocol.AirPurifierClient
import com.sahil.mipurifier.protocol.CloudDeviceTarget
import com.sahil.mipurifier.protocol.HttpXiaomiCloudClient
import com.sahil.mipurifier.protocol.HybridMiioTransport
import com.sahil.mipurifier.protocol.MiioUdpTransport
import com.sahil.mipurifier.protocol.PurifierStatus
import com.sahil.mipurifier.protocol.TransportRoute
import com.sahil.mipurifier.protocol.XiaomiCloudSessionManager
import com.sahil.mipurifier.protocol.XiaomiCloudTransport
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
 * operate on the same repository, curve decision state, transport, and cloud session manager.
 */
object PurifierAppGraph {
  @Volatile
  private var repositoryInstance: PurifierRepository? = null

  @Volatile
  private var cloudSessionManagerInstance: XiaomiCloudSessionManager? = null

  @Volatile
  private var outdoorClientInstance: HttpOutdoorAqiClient? = null

  fun init(context: Context): PurifierRepository {
    repositoryInstance?.let { return it }
    synchronized(this) {
      repositoryInstance?.let { return it }
      val appCtx = context.applicationContext
      val store = SharedPreferencesPurifierConfigStore(context = appCtx)
      val sessionStore = EncryptedCloudSessionStore(context = appCtx)
      val cloudApi = HttpXiaomiCloudClient()
      val sessionManager = XiaomiCloudSessionManager(cloudApi = cloudApi, sessionStore = sessionStore)
      cloudSessionManagerInstance = sessionManager

      val udpTransport = MiioUdpTransport(appContext = appCtx)
      val cloudTransport = XiaomiCloudTransport(
        sessionManager = sessionManager,
        cloudApi = cloudApi,
        targetProvider = {
          val cfg = repositoryInstance?.state?.value?.config ?: store.load()
          CloudDeviceTarget(
            did = cfg.cloudDeviceId,
            region = cfg.cloudRegion,
            model = cfg.detectedModelId,
            firmware = cfg.detectedFirmware,
          )
        },
      )
      val hybridTransport = HybridMiioTransport(
        udpTransport = udpTransport,
        cloudTransport = cloudTransport,
        isWifiConnected = { DeviceLocationProvider.isWifiConnected(appCtx) },
        currentNetworkHandle = { DeviceLocationProvider.currentNetworkHandle(appCtx) },
        isCloudFallbackAllowed = {
          (repositoryInstance?.state?.value?.config ?: store.load()).cloudEnabled
        },
      )

      val client = AirPurifierClient(transport = hybridTransport)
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

        override fun canUseCloud(): Boolean = sessionManager.isSignedInAndUsable()

        override fun activeTransportRoute(): TransportRoute = hybridTransport.lastRoute.value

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

  fun cloudSessionManager(context: Context): XiaomiCloudSessionManager {
    init(context)
    return checkNotNull(cloudSessionManagerInstance)
  }
}
