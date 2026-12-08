package com.sahil.mipurifier.protocol

import com.sahil.mipurifier.data.CloudSessionStore
import com.sahil.mipurifier.data.PurifierConfig
import com.sahil.mipurifier.data.PurifierConfigStore
import com.sahil.mipurifier.data.PurifierRepository
import com.sahil.mipurifier.data.SmartAutoController
import com.sahil.mipurifier.data.XiaomiCloudSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HybridMiioTransportTest {

  private class InMemorySessionStore(initial: XiaomiCloudSession?) : CloudSessionStore {
    private var current = initial
    override fun load(): XiaomiCloudSession? = current
    override fun save(session: XiaomiCloudSession) {
      current = session
    }
    override fun clear() {
      current = null
    }
  }

  private class InMemoryConfigStore(initial: PurifierConfig) : PurifierConfigStore {
    var config: PurifierConfig = initial
    override fun load(): PurifierConfig = config
    override fun save(config: PurifierConfig) {
      this.config = config
    }
  }

  private class FakeCloudGateway(
    private val propValues: MutableMap<Pair<Int, Int>, JsonPrimitive>,
  ) : XiaomiCloudGateway {
    val paths = mutableListOf<String>()

    override suspend fun startQrLogin(): CloudQrChallenge = error("unused")
    override suspend fun pollQrLogin(challenge: CloudQrChallenge): XiaomiCloudSession = error("unused")
    override suspend fun refreshSession(session: XiaomiCloudSession): XiaomiCloudSession = session
    override suspend fun listDevices(session: XiaomiCloudSession, region: String?): List<CloudDeviceSummary> = emptyList()

    override suspend fun executeEncryptedPost(
      session: XiaomiCloudSession,
      region: String,
      path: String,
      payloadJson: String,
    ): JsonObject {
      paths.add(path)
      val req = Json.parseToJsonElement(payloadJson).jsonObject
      return when (path) {
        "/miotspec/prop/get" -> buildJsonObject {
          put("code", 0)
          put(
            "result",
            buildJsonArray {
              for (el in req["params"]!!.jsonArray) {
                val obj = el.jsonObject
                val siid = obj["siid"]!!.jsonPrimitive.int
                val piid = obj["piid"]!!.jsonPrimitive.int
                val did = obj["did"]!!.jsonPrimitive.content
                val value = propValues[siid to piid]
                add(
                  buildJsonObject {
                    put("did", did)
                    put("siid", siid)
                    put("piid", piid)
                    if (value != null) {
                      put("code", 0)
                      put("value", value)
                    } else {
                      put("code", -4001)
                    }
                  }
                )
              }
            },
          )
        }
        "/miotspec/prop/set" -> buildJsonObject {
          put("code", 0)
          put(
            "result",
            buildJsonArray {
              for (el in req["params"]!!.jsonArray) {
                val obj = el.jsonObject
                val siid = obj["siid"]!!.jsonPrimitive.int
                val piid = obj["piid"]!!.jsonPrimitive.int
                val did = obj["did"]!!.jsonPrimitive.content
                propValues[siid to piid] = obj["value"]!!.jsonPrimitive
                add(
                  buildJsonObject {
                    put("did", did)
                    put("siid", siid)
                    put("piid", piid)
                    put("code", 0)
                  }
                )
              }
            },
          )
        }
        "/home/rpc/cloud_did_1" -> buildJsonObject {
          put("code", 0)
          put(
            "result",
            buildJsonObject {
              put("model", "zhimi.airpurifier.mb3")
              put("fw_ver", "2.1.1")
              put("mac", "AA:BB:CC:DD:EE:FF")
            },
          )
        }
        else -> error("Unexpected cloud path: $path")
      }
    }
  }

  private class FakeLanTransport(
    var failWith: Exception? = null,
    private val responseAqi: Int = 22,
  ) : MiioTransport {
    var rpcCount = 0

    override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> = emptyList()
    override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse =
      MiioPacket.HelloResponse(ByteArray(4), 1L, "0".repeat(32), true)

    override suspend fun sendRpc(
      ip: String,
      tokenHex: String,
      method: String,
      params: JsonElement,
      timeoutMs: Int,
      retries: Int,
    ): JsonElement {
      rpcCount++
      failWith?.let { throw it }
      if (method == "get_properties") {
        return buildJsonArray {
          for (el in params.jsonArray) {
            val obj = el.jsonObject
            val siid = obj["siid"]!!.jsonPrimitive.int
            val piid = obj["piid"]!!.jsonPrimitive.int
            val did = obj["did"]!!.jsonPrimitive.content
            val v = when (siid to piid) {
              2 to 2 -> JsonPrimitive(true)
              2 to 5 -> JsonPrimitive(0)
              3 to 6 -> JsonPrimitive(responseAqi)
              else -> null
            }
            if (v != null) {
              add(
                buildJsonObject {
                  put("did", did)
                  put("siid", siid)
                  put("piid", piid)
                  put("code", 0)
                  put("value", v)
                }
              )
            }
          }
        }
      }
      return JsonArray(emptyList())
    }
  }

  @Test
  fun hybridTransport_routesCellularDirectlyToCloudAndResetsCooldownOnNetworkChange() = runTest {
    val cloudProps = mutableMapOf(
      (2 to 2) to JsonPrimitive(true),
      (2 to 5) to JsonPrimitive(2),
      (3 to 6) to JsonPrimitive(49),
      (10 to 10) to JsonPrimitive(12),
    )
    val gateway = FakeCloudGateway(cloudProps)
    val sessionManager = XiaomiCloudSessionManager(
      cloudApi = gateway,
      sessionStore = InMemorySessionStore(
        XiaomiCloudSession(
          userId = "101",
          passToken = "pt",
          ssecurity = "ssec",
          serviceToken = "svc",
          deviceId = "dev123",
          country = "in",
        )
      ),
    )
    val cloudTransport = XiaomiCloudTransport(
      sessionManager = sessionManager,
      cloudApi = gateway,
      targetProvider = {
        CloudDeviceTarget(did = "cloud_did_1", region = "in", model = "zhimi.airpurifier.mb3")
      },
    )
    val lanTransport = FakeLanTransport(responseAqi = 19)

    var onWifi = false
    var netHandle = 100L
    var nowMs = 1_000L

    val hybrid = HybridMiioTransport(
      udpTransport = lanTransport,
      cloudTransport = cloudTransport,
      isWifiConnected = { onWifi },
      currentNetworkHandle = { netHandle },
      clockMs = { nowMs },
      lanCooldownMs = 30_000L,
    )
    val client = AirPurifierClient(transport = hybrid)

    // 1. On cellular: skips LAN UDP completely and reads from Xiaomi Cloud.
    val cloudStatus = client.fetchStatus(
      ip = "192.168.1.4",
      tokenHex = "a".repeat(32),
      knownModelId = "zhimi.airpurifier.mb3",
    )
    assertEquals(0, lanTransport.rpcCount)
    assertEquals(TransportRoute.XIAOMI_CLOUD, hybrid.lastRoute.value)
    assertEquals(49, cloudStatus.pm25)
    assertEquals(12, cloudStatus.favoriteLevel)
    assertTrue("/miotspec/prop/get" in gateway.paths)

    // 2. Join office Wi-Fi where LAN IP times out -> fails over to cloud & enters cooldown.
    onWifi = true
    netHandle = 200L
    lanTransport.failWith = MiioTimeoutException("Timed out")
    client.fetchStatus("192.168.1.4", "a".repeat(32), knownModelId = "zhimi.airpurifier.mb3")
    assertEquals(TransportRoute.XIAOMI_CLOUD, hybrid.lastRoute.value)
    val lanCountAfterFail = lanTransport.rpcCount

    // Still inside 30s cooldown on same Wi-Fi -> avoids retrying timed-out UDP.
    nowMs += 5_000L
    client.fetchStatus("192.168.1.4", "a".repeat(32), knownModelId = "zhimi.airpurifier.mb3")
    assertEquals(lanCountAfterFail, lanTransport.rpcCount)

    // 3. Switch back to home Wi-Fi (networkHandle changes) -> resets cooldown immediately and uses LAN.
    netHandle = 300L
    lanTransport.failWith = null
    val localStatus = client.fetchStatus("192.168.1.4", "a".repeat(32), knownModelId = "zhimi.airpurifier.mb3")
    assertEquals(TransportRoute.LOCAL_WIFI, hybrid.lastRoute.value)
    assertEquals(19, localStatus.pm25)
    assertTrue(lanTransport.rpcCount > lanCountAfterFail)
  }

  @Test
  fun repositoryAndWidget_workRemotelyOffWifiViaXiaomiCloud() = runTest(UnconfinedTestDispatcher()) {
    val cloudProps = mutableMapOf(
      (2 to 2) to JsonPrimitive(false),
      (2 to 5) to JsonPrimitive(0),
      (3 to 6) to JsonPrimitive(65),
    )
    val gateway = FakeCloudGateway(cloudProps)
    val sessionManager = XiaomiCloudSessionManager(
      cloudApi = gateway,
      sessionStore = InMemorySessionStore(
        XiaomiCloudSession(
          userId = "101",
          passToken = "pt",
          ssecurity = "ssec",
          serviceToken = "svc",
          deviceId = "dev123",
          country = "in",
        )
      ),
    )
    val cloudTransport = XiaomiCloudTransport(
      sessionManager = sessionManager,
      cloudApi = gateway,
      targetProvider = {
        CloudDeviceTarget(did = "cloud_did_1", region = "in", model = "zhimi.airpurifier.mb3")
      },
    )
    val lanTransport = FakeLanTransport()
    val hybrid = HybridMiioTransport(
      udpTransport = lanTransport,
      cloudTransport = cloudTransport,
      isWifiConnected = { false },
    )
    val controller = object : SmartAutoController {
      override fun startService() = Unit
      override fun stopService() = Unit
      override fun isOnWifi(): Boolean = false
      override fun canUseCloud(): Boolean = sessionManager.isSignedInAndUsable()
      override fun activeTransportRoute(): TransportRoute = hybrid.lastRoute.value
      override fun onStatusChanged(status: PurifierStatus?) = Unit
    }
    val repo = PurifierRepository(
      client = AirPurifierClient(hybrid),
      configStore = InMemoryConfigStore(
        PurifierConfig(
          ip = "",
          token = "",
          cloudDeviceId = "cloud_did_1",
          cloudRegion = "in",
          cloudEnabled = true,
          detectedModelId = "zhimi.airpurifier.mb3",
        )
      ),
      smartAutoController = controller,
      scope = backgroundScope,
    )

    repo.refreshOnce(showSpinner = true)
    assertEquals(TransportRoute.XIAOMI_CLOUD, repo.state.value.transportRoute)
    assertEquals(65, repo.state.value.status?.pm25)
    assertEquals(false, repo.state.value.status?.isOn)

    // Widget power toggle works away from home via Xiaomi Cloud.
    val toggled = repo.togglePowerFromWidget()
    assertNotNull(toggled)
    assertEquals(true, toggled?.isOn)
    assertEquals(TransportRoute.XIAOMI_CLOUD, repo.state.value.transportRoute)
    assertTrue("/miotspec/prop/set" in gateway.paths)
  }
}
