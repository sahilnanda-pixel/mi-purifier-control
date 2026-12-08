package com.sahil.mipurifier.protocol

import com.sahil.mipurifier.data.CloudSessionStore
import com.sahil.mipurifier.data.XiaomiCloudSession
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

enum class TransportRoute {
  NONE,
  LOCAL_WIFI,
  XIAOMI_CLOUD,
}

sealed interface CloudAuthState {
  data object SignedOut : CloudAuthState

  data class SignedIn(
    val userId: String,
    val country: String,
    val needsReauth: Boolean = false,
    val errorMessage: String? = null,
  ) : CloudAuthState
}

data class CloudDeviceTarget(
  val did: String,
  val region: String,
  val model: String? = null,
  val mac: String? = null,
  val firmware: String? = null,
) {
  val isConfigured: Boolean
    get() = did.isNotBlank() && region.isNotBlank()
}

/**
 * Coordinates encrypted session storage, single-flight passToken silent refresh, and Xiaomi Cloud sign-in.
 */
class XiaomiCloudSessionManager(
  private val cloudApi: XiaomiCloudGateway,
  private val sessionStore: CloudSessionStore,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val refreshMutex = Mutex()

  @Volatile
  private var cachedSession: XiaomiCloudSession? = runCatching { sessionStore.load() }.getOrNull()

  private val _authState = MutableStateFlow(toAuthState(cachedSession))
  val authState: StateFlow<CloudAuthState> = _authState.asStateFlow()

  fun currentSession(): XiaomiCloudSession? = cachedSession

  fun isSignedInAndUsable(): Boolean = cachedSession?.isUsable == true

  suspend fun startQrLogin(): CloudQrChallenge = cloudApi.startQrLogin()

  suspend fun completeQrLogin(
    challenge: CloudQrChallenge,
    preferredRegion: String? = null,
  ): Pair<XiaomiCloudSession, List<CloudDeviceSummary>> {
    val rawSession = cloudApi.pollQrLogin(challenge)
    val devices = cloudApi.listDevices(rawSession, region = preferredRegion)
    val inferredRegion = preferredRegion?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
      ?: devices.firstOrNull { it.isAirPurifier }?.server
      ?: devices.firstOrNull()?.server
      ?: rawSession.country
    val saved = rawSession.copy(
      country = inferredRegion.lowercase(),
      savedAtEpochMs = clockMs(),
      needsReauth = false,
    )
    persistSession(saved)
    return saved to devices
  }

  suspend fun refreshDeviceList(region: String? = null): List<CloudDeviceSummary> =
    withAuthenticatedSession { session ->
      val queryRegion = region?.takeIf { it.isNotBlank() } ?: session.country.ifBlank { null }
      cloudApi.listDevices(session, region = queryRegion)
    }

  fun updateRegionIfBlank(region: String) {
    val clean = region.trim().lowercase()
    val current = cachedSession ?: return
    if (clean.isNotEmpty() && current.country != clean) {
      persistSession(current.copy(country = clean))
    }
  }

  fun signOut() {
    cachedSession = null
    runCatching { sessionStore.clear() }
    _authState.value = CloudAuthState.SignedOut
  }

  suspend fun <T> withAuthenticatedSession(block: suspend (XiaomiCloudSession) -> T): T {
    val initial = cachedSession ?: throw XiaomiCloudAuthExpiredException("Not signed in to Xiaomi Cloud")
    if (initial.needsReauth) {
      throw XiaomiCloudAuthExpiredException("Xiaomi Cloud session expired — please sign in again in Settings")
    }
    if (!initial.isUsable) {
      return refreshAndExecute(failedToken = initial.serviceToken, block = block)
    }
    return try {
      block(initial)
    } catch (expired: XiaomiCloudAuthExpiredException) {
      refreshAndExecute(failedToken = initial.serviceToken, block = block)
    }
  }

  private suspend fun <T> refreshAndExecute(
    failedToken: String,
    block: suspend (XiaomiCloudSession) -> T,
  ): T {
    val refreshed = refreshMutex.withLock {
      val latest = cachedSession
        ?: throw XiaomiCloudAuthExpiredException("Not signed in to Xiaomi Cloud")
      if (latest.needsReauth) {
        throw XiaomiCloudAuthExpiredException("Xiaomi Cloud session expired — please sign in again in Settings")
      }
      if (latest.isUsable && latest.serviceToken.isNotBlank() && latest.serviceToken != failedToken) {
        latest
      } else {
        try {
          cloudApi.refreshSession(latest).also { persistSession(it) }
        } catch (expired: XiaomiCloudAuthExpiredException) {
          val invalidated = latest.copy(
            ssecurity = "",
            serviceToken = "",
            needsReauth = true,
          )
          persistSession(invalidated, expired.message)
          throw expired
        }
      }
    }
    return try {
      block(refreshed)
    } catch (authEx: XiaomiCloudAuthExpiredException) {
      val invalidated = refreshed.copy(
        ssecurity = "",
        serviceToken = "",
        needsReauth = true,
      )
      persistSession(invalidated, authEx.message)
      throw authEx
    }
  }

  private fun persistSession(session: XiaomiCloudSession, errorMessage: String? = null) {
    cachedSession = session
    runCatching { sessionStore.save(session) }
    _authState.value = toAuthState(session, errorMessage)
  }

  private fun toAuthState(session: XiaomiCloudSession?, errorMessage: String? = null): CloudAuthState =
    if (session == null) {
      CloudAuthState.SignedOut
    } else {
      CloudAuthState.SignedIn(
        userId = session.userId,
        country = session.country,
        needsReauth = session.needsReauth || !session.isUsable,
        errorMessage = errorMessage,
      )
    }
}

/**
 * [MiioTransport] backed by encrypted Xiaomi Cloud MIoT / home RPC calls on api.io.mi.com.
 */
class XiaomiCloudTransport(
  private val sessionManager: XiaomiCloudSessionManager,
  private val cloudApi: XiaomiCloudGateway,
  private val targetProvider: () -> CloudDeviceTarget?,
) : MiioTransport {

  private val rpcId = AtomicInteger(1)

  fun isReady(): Boolean {
    val target = targetProvider()
    return target != null && target.isConfigured && sessionManager.isSignedInAndUsable()
  }

  override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> = emptyList()

  override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse {
    throw MiioProtocolException("Local handshake requires home Wi-Fi")
  }

  override suspend fun sendRpc(
    ip: String,
    tokenHex: String,
    method: String,
    params: JsonElement,
    timeoutMs: Int,
    retries: Int,
  ): JsonElement {
    val target = targetProvider()
      ?.takeIf { it.isConfigured }
      ?: throw MiioProtocolException("Purifier is not linked to a Xiaomi Cloud device")

    return when (method) {
      "miIO.info" -> fetchCloudDeviceInfo(target)
      "get_properties" -> executeCloudProperties(
        target = target,
        path = "/miotspec/prop/get",
        method = method,
        params = params,
        includeValues = false,
      )
      "set_properties" -> executeCloudProperties(
        target = target,
        path = "/miotspec/prop/set",
        method = method,
        params = params,
        includeValues = true,
      )
      else -> sendRawHomeRpc(target, method, params)
    }
  }

  private suspend fun fetchCloudDeviceInfo(target: CloudDeviceTarget): JsonElement {
    return try {
      sendRawHomeRpc(target, "miIO.info", JsonArray(emptyList()))
    } catch (auth: XiaomiCloudAuthExpiredException) {
      throw auth
    } catch (ex: Exception) {
      val model = target.model ?: throw ex
      buildJsonObject {
        put("model", model)
        target.firmware?.let { put("fw_ver", it) }
        target.mac?.let { put("mac", it) }
      }
    }
  }

  private suspend fun executeCloudProperties(
    target: CloudDeviceTarget,
    path: String,
    method: String,
    params: JsonElement,
    includeValues: Boolean,
  ): JsonElement {
    val array = params as? JsonArray
      ?: throw MiioProtocolException("Expected array params for $method")

    val wireNames = mutableMapOf<Pair<Int, Int>, String>()
    val cloudParams = buildJsonArray {
      for (item in array) {
        val obj = item.jsonObject
        val siid = obj["siid"]?.jsonPrimitive?.intOrNull ?: continue
        val piid = obj["piid"]?.jsonPrimitive?.intOrNull ?: continue
        obj["did"]?.jsonPrimitive?.content?.let { wireNames[siid to piid] = it }
        add(
          buildJsonObject {
            put("did", target.did)
            put("siid", siid)
            put("piid", piid)
            if (includeValues) {
              obj["value"]?.let { put("value", it) }
            }
          }
        )
      }
    }

    val payload = buildJsonObject {
      put("params", cloudParams)
    }.toString()

    return try {
      val envelope = sessionManager.withAuthenticatedSession { session ->
        cloudApi.executeEncryptedPost(
          session = session,
          region = target.region.ifBlank { session.country },
          path = path,
          payloadJson = payload,
        )
      }
      val result = XiaomiCloudParsers.extractResultElement(envelope)
      remapWireNames(result, wireNames)
    } catch (auth: XiaomiCloudAuthExpiredException) {
      throw auth
    } catch (apiEx: XiaomiCloudApiException) {
      if (apiEx.code == -7) {
        throw MiioDeviceException(apiEx.code, "Purifier is offline on Xiaomi Cloud")
      }
      // Fallback to /home/rpc/<did> if the region or device rejects /miotspec/prop/*.
      val rpcResult = sendRawHomeRpc(target, method, params)
      remapWireNames(rpcResult, wireNames)
    }
  }

  private suspend fun sendRawHomeRpc(
    target: CloudDeviceTarget,
    method: String,
    params: JsonElement,
  ): JsonElement {
    val payload = buildJsonObject {
      put("id", rpcId.getAndIncrement())
      put("method", method)
      put("params", params)
    }.toString()

    val envelope = sessionManager.withAuthenticatedSession { session ->
      cloudApi.executeEncryptedPost(
        session = session,
        region = target.region.ifBlank { session.country },
        path = "/home/rpc/${target.did}",
        payloadJson = payload,
      )
    }
    return XiaomiCloudParsers.extractResultElement(envelope)
  }

  private fun remapWireNames(
    result: JsonElement,
    wireNames: Map<Pair<Int, Int>, String>,
  ): JsonElement {
    val arr = result as? JsonArray ?: return result
    return buildJsonArray {
      for (item in arr) {
        val obj = item as? JsonObject
        if (obj == null) {
          add(item)
          continue
        }
        val siid = obj["siid"]?.jsonPrimitive?.intOrNull
        val piid = obj["piid"]?.jsonPrimitive?.intOrNull
        val wireName = if (siid != null && piid != null) wireNames[siid to piid] else null
        if (wireName == null) {
          add(obj)
        } else {
          add(
            buildJsonObject {
              for ((k, v) in obj) {
                if (k != "did") put(k, v)
              }
              put("did", wireName)
            }
          )
        }
      }
    }
  }
}

/**
 * Prefers local Wi-Fi UDP (port 54321) when available on LAN and seamlessly fails over
 * to [XiaomiCloudTransport] when away from home or on an external Wi-Fi network.
 */
class HybridMiioTransport(
  private val udpTransport: MiioTransport,
  private val cloudTransport: XiaomiCloudTransport,
  private val isWifiConnected: () -> Boolean,
  private val currentNetworkHandle: () -> Long? = { null },
  private val isCloudFallbackAllowed: () -> Boolean = { true },
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val lanCooldownMs: Long = 30_000L,
) : MiioTransport {

  private val _lastRoute = MutableStateFlow(TransportRoute.NONE)
  val lastRoute: StateFlow<TransportRoute> = _lastRoute.asStateFlow()

  @Volatile
  private var lastObservedNetworkHandle: Long? = null

  @Volatile
  private var lanSkipUntilMs: Long = 0L

  fun resetLanCooldown() {
    lanSkipUntilMs = 0L
  }

  override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> =
    udpTransport.discoverDevices(timeoutMs)

  override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse =
    udpTransport.handshake(ip, timeoutMs)

  override suspend fun sendRpc(
    ip: String,
    tokenHex: String,
    method: String,
    params: JsonElement,
    timeoutMs: Int,
    retries: Int,
  ): JsonElement {
    val activeHandle = currentNetworkHandle()
    if (activeHandle != lastObservedNetworkHandle) {
      lastObservedNetworkHandle = activeHandle
      lanSkipUntilMs = 0L
    }

    val wifi = isWifiConnected()
    val hasLanCreds = ip.isNotBlank() && tokenHex.length == 32
    val cloudReady = isCloudFallbackAllowed() && cloudTransport.isReady()

    if (wifi && hasLanCreds) {
      val now = clockMs()
      if (cloudReady && now < lanSkipUntilMs) {
        return sendViaCloud(ip, tokenHex, method, params, timeoutMs, retries)
      }
      return try {
        val udpTimeout = if (cloudReady) minOf(timeoutMs, FAST_LAN_TIMEOUT_MS) else timeoutMs
        val udpRetries = if (cloudReady) 1 else retries
        val response = udpTransport.sendRpc(ip, tokenHex, method, params, udpTimeout, udpRetries)
        lanSkipUntilMs = 0L
        _lastRoute.value = TransportRoute.LOCAL_WIFI
        response
      } catch (ex: Exception) {
        val recoverableByCloud =
          ex is IOException || ex is MiioTimeoutException || ex is MiioProtocolException
        if (cloudReady && recoverableByCloud) {
          lanSkipUntilMs = clockMs() + lanCooldownMs
          sendViaCloud(ip, tokenHex, method, params, timeoutMs, retries)
        } else {
          throw ex
        }
      }
    }

    if (cloudReady) {
      return sendViaCloud(ip, tokenHex, method, params, timeoutMs, retries)
    }

    if (!wifi) {
      throw MiioProtocolException("Switch to home Wi-Fi or sign in to Xiaomi Cloud for remote control")
    }
    throw MiioProtocolException("Enter purifier IP and token or sign in to Xiaomi Cloud")
  }

  private suspend fun sendViaCloud(
    ip: String,
    tokenHex: String,
    method: String,
    params: JsonElement,
    timeoutMs: Int,
    retries: Int,
  ): JsonElement {
    val response = cloudTransport.sendRpc(ip, tokenHex, method, params, timeoutMs, retries)
    _lastRoute.value = TransportRoute.XIAOMI_CLOUD
    return response
  }

  companion object {
    private const val FAST_LAN_TIMEOUT_MS = 1500
  }
}
