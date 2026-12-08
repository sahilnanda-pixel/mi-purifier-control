package com.sahil.mipurifier.protocol

import com.sahil.mipurifier.data.PurifierConfig
import com.sahil.mipurifier.data.PurifierConfigStore
import com.sahil.mipurifier.data.PurifierRepository
import com.sahil.mipurifier.data.SmartAutoController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AirPurifierClientTest {

  private class FakeMiioTransport(
    private val modelId: String,
    private val propertyValues: MutableMap<Pair<Int, Int>, JsonPrimitive> = mutableMapOf(),
  ) : MiioTransport {
    val calls = mutableListOf<Pair<String, JsonElement>>()
    var failNextSet: Exception? = null

    override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> = emptyList()

    override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse =
      MiioPacket.HelloResponse(ByteArray(4), 100L, "0".repeat(32), true)

    override suspend fun sendRpc(
      ip: String,
      tokenHex: String,
      method: String,
      params: JsonElement,
      timeoutMs: Int,
      retries: Int,
    ): JsonElement {
      calls.add(method to params)
      return when (method) {
        "miIO.info" -> buildJsonObject {
          put("model", modelId)
          put("fw_ver", "2.1.1")
          put("mac", "AA:BB:CC:DD:EE:FF")
        }
        "get_properties" -> buildJsonArray {
          for (item in params.jsonArray) {
            val obj = item.jsonObject
            val siid = obj["siid"]!!.jsonPrimitive.int
            val piid = obj["piid"]!!.jsonPrimitive.int
            val did = obj["did"]!!.jsonPrimitive.content
            val value = propertyValues[siid to piid]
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
        }
        "set_properties" -> {
          failNextSet?.let {
            failNextSet = null
            throw it
          }
          buildJsonArray {
            for (item in params.jsonArray) {
              val obj = item.jsonObject
              val siid = obj["siid"]!!.jsonPrimitive.int
              val piid = obj["piid"]!!.jsonPrimitive.int
              val did = obj["did"]!!.jsonPrimitive.content
              propertyValues[siid to piid] = obj["value"]!!.jsonPrimitive
              add(
                buildJsonObject {
                  put("did", did)
                  put("siid", siid)
                  put("piid", piid)
                  put("code", 0)
                }
              )
            }
          }
        }
        else -> JsonArray(emptyList())
      }
    }
  }

  private class InMemoryConfigStore(
    initial: PurifierConfig,
    var cachedStatus: PurifierStatus? = null,
    var cachedOutdoor: com.sahil.mipurifier.data.OutdoorAqiReading? = null,
  ) : PurifierConfigStore {
    var current: PurifierConfig = initial
    override fun load(): PurifierConfig = current
    override fun save(config: PurifierConfig) {
      current = config
    }

    override fun loadCachedStatus(profilePreference: ProfilePreference): PurifierStatus? = cachedStatus
    override fun saveCachedStatus(status: PurifierStatus?) {
      cachedStatus = status
    }

    override fun loadCachedOutdoorAqi(): com.sahil.mipurifier.data.OutdoorAqiReading? = cachedOutdoor
    override fun saveCachedOutdoorAqi(reading: com.sahil.mipurifier.data.OutdoorAqiReading?) {
      cachedOutdoor = reading
    }
  }

  private class FakeSmartAutoController : SmartAutoController {
    var serviceStartedCalls = 0
    var serviceStoppedCalls = 0
    var wifiConnected = true

    override fun startService() {
      serviceStartedCalls++
    }

    override fun stopService() {
      serviceStoppedCalls++
    }

    override fun isOnWifi(): Boolean = wifiConnected
    override fun onStatusChanged(status: PurifierStatus?) = Unit
  }

  @Test
  fun fetchStatus_mb3_wakesUpAqiAndReadsAllSensors() = runTest {
    val props = mutableMapOf(
      (2 to 2) to JsonPrimitive(true),
      (2 to 4) to JsonPrimitive(2),
      (2 to 5) to JsonPrimitive(2),
      (3 to 6) to JsonPrimitive(24),
      (3 to 7) to JsonPrimitive(48),
      (3 to 8) to JsonPrimitive(23.6f),
      (4 to 3) to JsonPrimitive(79),
      (4 to 5) to JsonPrimitive(512),
      (5 to 1) to JsonPrimitive(false),
      (6 to 1) to JsonPrimitive(1),
      (6 to 6) to JsonPrimitive(true),
      (7 to 1) to JsonPrimitive(false),
      (10 to 7) to JsonPrimitive(1100),
      (10 to 8) to JsonPrimitive(1095),
      (10 to 10) to JsonPrimitive(7),
    )
    val transport = FakeMiioTransport("zhimi.airpurifier.mb3", props)
    val client = AirPurifierClient(transport) { 999L }

    val status = client.fetchStatus("192.168.1.50", "a".repeat(32))

    assertEquals("zhimi.airpurifier.mb3", status.modelId)
    assertTrue(status.isOn)
    assertEquals(PurifierMode.FAVORITE, status.mode)
    assertEquals(24, status.pm25)
    assertEquals(48, status.humidityPercent)
    assertEquals(23.6f, status.temperatureC!!, 0.01f)
    assertEquals(79, status.filterLifePercent)
    assertEquals(1095, status.motorSpeedRpm)
    assertEquals(7, status.favoriteLevel)
    assertEquals(LedBrightnessMode.DIM, status.ledBrightness)
    assertFalse(status.buzzerOn!!)

    val wakeupCall = transport.calls.firstOrNull { it.first == "set_properties" }
    val wakeupObj = wakeupCall!!.second.jsonArray.first().jsonObject
    assertEquals(13, wakeupObj["siid"]!!.jsonPrimitive.int)
    assertEquals(9, wakeupObj["piid"]!!.jsonPrimitive.int)
    assertEquals(5, wakeupObj["value"]!!.jsonPrimitive.int)

    val getCalls = transport.calls.filter { it.first == "get_properties" }
    assertTrue(getCalls.all { it.second.jsonArray.size <= 12 })
  }

  @Test
  fun fetchStatus_mb4_uses3CMappingAndSnapsFavoriteRpm() = runTest {
    val props = mutableMapOf(
      (2 to 1) to JsonPrimitive(true),
      (2 to 4) to JsonPrimitive(0),
      (3 to 4) to JsonPrimitive(11),
      (4 to 1) to JsonPrimitive(90),
      (6 to 1) to JsonPrimitive(true),
      (7 to 2) to JsonPrimitive(5),
      (8 to 1) to JsonPrimitive(false),
      (9 to 1) to JsonPrimitive(640),
      (9 to 3) to JsonPrimitive(1200),
    )
    val transport = FakeMiioTransport("zhimi.airpurifier.mb4", props)
    val client = AirPurifierClient(transport) { 1000L }

    val status = client.fetchStatus("192.168.1.60", "b".repeat(32))
    assertEquals(PurifierModelFamily.PURIFIER_3C, status.spec.family)
    assertEquals(11, status.pm25)
    assertNull(status.temperatureC)
    assertEquals(5, status.ledBrightnessLevel)

    client.setFavoriteRpm("192.168.1.60", "b".repeat(32), status.spec, 1347, ensurePowerOn = false)
    assertEquals(2, props[2 to 4]!!.int)
    assertEquals(1350, props[9 to 3]!!.int)
  }

  @Test
  fun repository_revertsOptimisticPowerOnFailure() = runTest(UnconfinedTestDispatcher()) {
    val props = mutableMapOf(
      (2 to 2) to JsonPrimitive(true),
      (2 to 5) to JsonPrimitive(0),
      (3 to 6) to JsonPrimitive(10),
    )
    val transport = FakeMiioTransport("zhimi.airpurifier.mb3", props)
    val client = AirPurifierClient(transport)
    val store = InMemoryConfigStore(
      PurifierConfig(ip = "192.168.1.50", token = "c".repeat(32), detectedModelId = "zhimi.airpurifier.mb3")
    )
    val repo = PurifierRepository(client, store, scope = backgroundScope)

    repo.refreshOnce()
    assertTrue(repo.state.value.status!!.isOn)

    transport.failNextSet = MiioTimeoutException("Packet dropped")
    repo.setPower(false)

    assertTrue(repo.state.value.status!!.isOn)
    assertEquals("Packet dropped", repo.state.value.actionError)
  }

  @Test
  fun repository_smartAutoStartsAndStopsServiceOnModeSwitch() = runTest(UnconfinedTestDispatcher()) {
    val props = mutableMapOf(
      (2 to 2) to JsonPrimitive(true),
      (2 to 5) to JsonPrimitive(0),
      (3 to 6) to JsonPrimitive(52),
    )
    val transport = FakeMiioTransport("zhimi.airpurifier.mb3", props)
    val client = AirPurifierClient(transport)
    val store = InMemoryConfigStore(
      PurifierConfig(
        ip = "192.168.1.50",
        token = "d".repeat(32),
        detectedModelId = "zhimi.airpurifier.mb3",
        smartAutoEnabled = false,
      )
    )
    val controller = FakeSmartAutoController()
    val repo = PurifierRepository(
      client = client,
      configStore = store,
      smartAutoController = controller,
      scope = backgroundScope,
    )

    repo.refreshOnce()
    repo.enableSmartAuto()

    assertTrue(repo.state.value.config.smartAutoEnabled)
    assertEquals(1, controller.serviceStartedCalls)
    assertEquals(14, props[10 to 10]!!.int) // PM2.5 = 52 -> hits Max Level 14

    repo.setMode(PurifierMode.SLEEP)
    assertFalse(repo.state.value.config.smartAutoEnabled)
    assertTrue(controller.serviceStoppedCalls >= 1)
  }

  @Test
  fun repository_hydratesCachedStateImmediatelyAndResistsSinglePollGlitch() = runTest(UnconfinedTestDispatcher()) {
    val spec = PurifierProfiles.forModel("zhimi.airpurifier.mb3")
    val cachedStatus = PurifierStatus(
      modelId = "zhimi.airpurifier.mb3",
      firmwareVersion = "2.0.5",
      spec = spec,
      isOn = true,
      mode = PurifierMode.FAVORITE,
      fanLevel = 2,
      favoriteLevel = 14,
      favoriteRpm = 2150,
      motorSpeedRpm = 2150,
      pm25 = 112,
      humidityPercent = 73,
      temperatureC = 23.4f,
      filterLifePercent = 92,
      filterHoursUsed = 400,
      buzzerOn = true,
      ledOn = true,
      ledBrightness = LedBrightnessMode.BRIGHT,
      ledBrightnessLevel = null,
      childLockOn = false,
      lastUpdatedEpochMs = 500L,
    )
    val store = InMemoryConfigStore(
      initial = PurifierConfig(
        ip = "192.168.1.4",
        token = "e".repeat(32),
        detectedModelId = "zhimi.airpurifier.mb3",
        smartAutoEnabled = true,
      ),
      cachedStatus = cachedStatus,
    )
    val failingTransport = object : MiioTransport {
      override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> = emptyList()
      override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse =
        throw MiioTimeoutException("transient wakeup drop")

      override suspend fun sendRpc(
        ip: String,
        tokenHex: String,
        method: String,
        params: JsonElement,
        timeoutMs: Int,
        retries: Int,
      ): JsonElement = throw MiioTimeoutException("transient wakeup drop")
    }
    val repo = PurifierRepository(AirPurifierClient(failingTransport), store, scope = backgroundScope)

    // Cold start immediately shows Connected + cached status instead of ConnectingCard spinner
    assertEquals(com.sahil.mipurifier.data.ConnectionStatus.Connected, repo.state.value.connectionStatus)
    assertEquals(112, repo.state.value.status?.pm25)

    // First failed poll stays Connected instead of flashing Offline on a single dropped packet
    repo.refreshOnce(showSpinner = false)
    assertEquals(com.sahil.mipurifier.data.ConnectionStatus.Connected, repo.state.value.connectionStatus)

    // Second consecutive failed poll surfaces Offline / Error
    repo.refreshOnce(showSpinner = false)
    assertTrue(repo.state.value.connectionStatus is com.sahil.mipurifier.data.ConnectionStatus.Error)
  }

  @Test
  fun repository_defaultsToSmartAutoAndRestoresOnPowerOn() = runTest(UnconfinedTestDispatcher()) {
    val props = mutableMapOf(
      (2 to 2) to JsonPrimitive(false),
      (2 to 5) to JsonPrimitive(0),
      (3 to 6) to JsonPrimitive(52),
    )
    val transport = FakeMiioTransport("zhimi.airpurifier.mb3", props)
    val client = AirPurifierClient(transport)
    val store = InMemoryConfigStore(
      PurifierConfig(ip = "192.168.1.50", token = "f".repeat(32), detectedModelId = "zhimi.airpurifier.mb3")
    )
    val controller = FakeSmartAutoController()
    val repo = PurifierRepository(
      client = client,
      configStore = store,
      smartAutoController = controller,
      scope = backgroundScope,
    )

    // Default config enables Smart (<50) automatically.
    assertTrue(repo.state.value.config.smartAutoEnabled)

    // Refresh while powered OFF must NOT turn the purifier on unexpectedly.
    repo.refreshOnce()
    assertFalse(repo.state.value.status!!.isOn)
    assertEquals(false, props[2 to 2]!!.content.toBooleanStrict())

    // Powering ON from app enters Smart (<50) immediately at evaluated curve level.
    repo.setPower(true)
    assertTrue(repo.state.value.status!!.isOn)
    assertTrue(repo.state.value.config.smartAutoEnabled)
    assertEquals(PurifierMode.FAVORITE, repo.state.value.status!!.mode)
    assertEquals(14, props[10 to 10]!!.int)

    // Powering OFF disables Smart (<50), and widget power ON restores Smart (<50).
    repo.setPower(false)
    assertFalse(repo.state.value.status!!.isOn)
    assertFalse(repo.state.value.config.smartAutoEnabled)

    val widgetOn = repo.togglePowerFromWidget()
    assertTrue(widgetOn!!.isOn)
    assertTrue(repo.state.value.config.smartAutoEnabled)
    assertEquals(PurifierMode.FAVORITE, widgetOn.mode)
    assertEquals(14, widgetOn.favoriteLevel)
  }
}
