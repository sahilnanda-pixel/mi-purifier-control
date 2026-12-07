package com.sahil.mipurifier.protocol

import android.content.Context
import android.net.wifi.WifiManager
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

interface MiioTransport {
  suspend fun discoverDevices(timeoutMs: Int = 2200): List<DiscoveredDevice>

  suspend fun handshake(ip: String, timeoutMs: Int = 2500): MiioPacket.HelloResponse

  suspend fun sendRpc(
    ip: String,
    tokenHex: String,
    method: String,
    params: JsonElement = JsonArray(emptyList()),
    timeoutMs: Int = 3000,
    retries: Int = 2,
  ): JsonElement
}

/**
 * UDP transport for Xiaomi's local miIO protocol on port 54321.
 * Serializes commands per session via a Mutex so sequence IDs and device timestamps stay monotonic.
 */
class MiioUdpTransport(
  private val appContext: Context? = null,
  private val handshakeTtlMs: Long = 300_000L,
) : MiioTransport {

  private val mutex = Mutex()
  private val json = Json { ignoreUnknownKeys = true }

  private var sessionIp: String? = null
  private var sessionTokenHex: String? = null
  private var sessionDeviceId: ByteArray? = null
  private var sessionDeviceTsSec: Long = 0L
  private var lastContactElapsedMs: Long = 0L
  private var sequenceId: Int = 0

  override suspend fun discoverDevices(timeoutMs: Int): List<DiscoveredDevice> =
    withContext(Dispatchers.IO) {
      val wifiManager = appContext?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      val multicastLock = wifiManager?.createMulticastLock("MiPurifierDiscovery")?.apply {
        setReferenceCounted(false)
        runCatching { acquire() }
      }
      try {
        val found = linkedMapOf<String, DiscoveredDevice>()
        val targets = collectBroadcastAddresses()
        DatagramSocket().use { socket ->
          socket.broadcast = true
          socket.soTimeout = 700
          repeat(3) {
            for (addr in targets) {
              runCatching {
                val packet = DatagramPacket(
                  MiioPacket.HELLO_PACKET,
                  MiioPacket.HELLO_PACKET.size,
                  addr,
                  MiioPacket.MIIO_PORT,
                )
                socket.send(packet)
              }
            }
            val deadline = System.currentTimeMillis() + (timeoutMs / 3).coerceAtLeast(400)
            val buffer = ByteArray(1024)
            while (System.currentTimeMillis() < deadline) {
              try {
                val reply = DatagramPacket(buffer, buffer.size)
                socket.receive(reply)
                val ip = reply.address.hostAddress ?: continue
                val parsed = runCatching {
                  MiioPacket.parseHelloResponse(reply.data.copyOf(reply.length))
                }.getOrNull() ?: continue
                if (!found.containsKey(ip)) {
                  found[ip] = DiscoveredDevice(
                    ip = ip,
                    deviceIdHex = MiioPacket.bytesToHex(parsed.deviceId),
                    tokenHexIfExposed = if (parsed.isTokenMasked) null else parsed.rawTokenHex,
                  )
                }
              } catch (_: SocketTimeoutException) {
                break
              }
            }
          }
        }
        found.values.toList()
      } finally {
        runCatching {
          if (multicastLock?.isHeld == true) multicastLock.release()
        }
      }
    }

  override suspend fun handshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse =
    withContext(Dispatchers.IO) {
      performUnicastHandshake(ip.trim(), timeoutMs)
    }

  override suspend fun sendRpc(
    ip: String,
    tokenHex: String,
    method: String,
    params: JsonElement,
    timeoutMs: Int,
    retries: Int,
  ): JsonElement = mutex.withLock {
    withContext(Dispatchers.IO) {
      val cleanIp = ip.trim()
      require(cleanIp.isNotEmpty()) { "Purifier IP address is required." }
      val tokenBytes = MiioPacket.parseTokenHex(tokenHex)

      if (cleanIp != sessionIp || tokenHex != sessionTokenHex) {
        sessionIp = cleanIp
        sessionTokenHex = tokenHex
        sessionDeviceId = null
        lastContactElapsedMs = 0L
      }

      var attempt = 0
      var lastError: Throwable? = null
      while (attempt <= retries) {
        try {
          if (needsHandshake()) {
            val hello = performUnicastHandshake(cleanIp, timeoutMs.coerceAtMost(1200))
            sessionDeviceId = hello.deviceId
            sessionDeviceTsSec = hello.timestampSec
            lastContactElapsedMs = System.currentTimeMillis()
          }

          val deviceId = sessionDeviceId
            ?: throw MiioProtocolException("Missing device ID after handshake.")
          val reqId = nextRequestId()
          val requestJson = buildJsonObject {
            put("id", reqId)
            put("method", method)
            put("params", params)
          }.toString()

          val elapsedSec = if (lastContactElapsedMs > 0L) {
            ((System.currentTimeMillis() - lastContactElapsedMs) / 1000L).coerceAtLeast(1L)
          } else {
            1L
          }
          val packetBytes = MiioPacket.buildCommandPacket(
            deviceId = deviceId,
            timestampSec = sessionDeviceTsSec + elapsedSec,
            token = tokenBytes,
            jsonPayload = requestJson,
          )

          val responseBytes = sendAndReceiveUdp(cleanIp, packetBytes, timeoutMs)
          val parsed = MiioPacket.parseCommandResponse(responseBytes, tokenBytes)
          sessionDeviceTsSec = parsed.timestampSec
          lastContactElapsedMs = System.currentTimeMillis()

          val root = json.parseToJsonElement(parsed.payloadJson).jsonObject
          root["id"]?.jsonPrimitive?.intOrNull?.let { sequenceId = it }

          val errorObj = root["error"] as? JsonObject
          if (errorObj != null) {
            val code = errorObj["code"]?.jsonPrimitive?.intOrNull ?: -1
            val message = errorObj["message"]?.jsonPrimitive?.content ?: "Unknown device error"
            if (code == -30001 || code == -9999) {
              throw MiioRecoverableException(code, message)
            }
            throw MiioDeviceException(code, message)
          }
          return@withContext root["result"] ?: root
        } catch (ex: MiioInvalidTokenException) {
          throw ex
        } catch (ex: MiioDeviceException) {
          throw ex
        } catch (ex: MiioRecoverableException) {
          lastError = ex
          sessionDeviceId = null
          sequenceId += 100
        } catch (ex: MiioTimeoutException) {
          lastError = ex
          sessionDeviceId = null
          sequenceId += 100
        } catch (ex: IOException) {
          lastError = MiioException("Network error talking to $cleanIp: ${ex.message}", ex)
          sessionDeviceId = null
          sequenceId += 100
        }
        attempt++
      }

      throw (lastError ?: MiioTimeoutException("No response from purifier at $cleanIp"))
    }
  }

  private fun needsHandshake(): Boolean {
    if (sessionDeviceId == null) return true
    return (System.currentTimeMillis() - lastContactElapsedMs) >= handshakeTtlMs
  }

  private fun nextRequestId(): Int {
    sequenceId += 1
    if (sequenceId >= 9999) {
      sequenceId = 1
    }
    return sequenceId
  }

  private fun performUnicastHandshake(ip: String, timeoutMs: Int): MiioPacket.HelloResponse {
    var lastException: Exception? = null
    repeat(2) {
      try {
        val raw = sendAndReceiveUdp(ip, MiioPacket.HELLO_PACKET, timeoutMs)
        return MiioPacket.parseHelloResponse(raw)
      } catch (ex: Exception) {
        lastException = ex
      }
    }
    throw MiioTimeoutException(
      "Could not reach purifier at $ip on UDP port ${MiioPacket.MIIO_PORT}. Make sure you are on the same home Wi-Fi.",
      lastException,
    )
  }

  private fun sendAndReceiveUdp(ip: String, payload: ByteArray, timeoutMs: Int): ByteArray {
    val address = InetAddress.getByName(ip)
    DatagramSocket().use { socket ->
      socket.soTimeout = timeoutMs
      val outPacket = DatagramPacket(payload, payload.size, address, MiioPacket.MIIO_PORT)
      socket.send(outPacket)
      val buffer = ByteArray(8192)
      val inPacket = DatagramPacket(buffer, buffer.size)
      try {
        socket.receive(inPacket)
      } catch (ex: SocketTimeoutException) {
        throw MiioTimeoutException("Timed out waiting for purifier at $ip", ex)
      }
      return inPacket.data.copyOf(inPacket.length)
    }
  }

  private fun collectBroadcastAddresses(): List<InetAddress> {
    val addresses = linkedSetOf<InetAddress>()
    runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces()
      while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (!iface.isUp || iface.isLoopback) continue
        val ifaceAddrs: List<InterfaceAddress> = iface.interfaceAddresses
        for (ia in ifaceAddrs) {
          val broadcast = ia.broadcast
          if (broadcast is Inet4Address) {
            addresses.add(broadcast)
          }
        }
      }
    }
    runCatching { addresses.add(InetAddress.getByName("255.255.255.255")) }
    return addresses.toList()
  }

  private class MiioRecoverableException(code: Int, message: String) :
    MiioException("Recoverable error ($code): $message")
}
