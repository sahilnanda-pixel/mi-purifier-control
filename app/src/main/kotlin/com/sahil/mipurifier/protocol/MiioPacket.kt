package com.sahil.mipurifier.protocol

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Low-level binary packet codec for Xiaomi's local miIO UDP protocol (port 54321).
 *
 * Packet layout (32-byte header + optional AES-128-CBC encrypted JSON payload):
 * - bytes 0..1:   magic 0x2131
 * - bytes 2..3:   total packet length (big-endian uint16)
 * - bytes 4..7:   unknown (0xFFFFFFFF in hello, 0x00000000 in commands)
 * - bytes 8..11:  device ID (4 bytes)
 * - bytes 12..15: timestamp in seconds (big-endian uint32)
 * - bytes 16..31: MD5(header[0..15] + token + encryptedPayload) or token in unprovisioned hello
 * - bytes 32..N:  AES-128-CBC(PKCS5Padding) of (utf8Json + 0x00)
 */
object MiioPacket {
  const val MIIO_PORT = 54321
  const val HEADER_SIZE = 32
  private const val MAGIC_BYTE_0 = 0x21.toByte()
  private const val MAGIC_BYTE_1 = 0x31.toByte()

  val HELLO_PACKET: ByteArray = hexToBytes(
    "21310020ffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
  )

  data class HelloResponse(
    val deviceId: ByteArray,
    val timestampSec: Long,
    val rawTokenHex: String,
    val isTokenMasked: Boolean,
  )

  data class CommandResponse(
    val deviceId: ByteArray,
    val timestampSec: Long,
    val payloadJson: String,
  )

  /** Normalizes and validates a 32-character hex device token into 16 raw bytes. */
  fun parseTokenHex(tokenInput: String): ByteArray {
    val cleaned = tokenInput.trim().replace(":", "").replace("-", "").replace(" ", "")
    require(cleaned.length == 32 && cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
      "Token must be exactly 32 hexadecimal characters."
    }
    return hexToBytes(cleaned)
  }

  /** Derives the AES-128 key and IV from a 16-byte token: key = MD5(token), iv = MD5(key + token). */
  fun deriveKeyIv(token: ByteArray): Pair<ByteArray, ByteArray> {
    require(token.size == 16) { "Token must be 16 bytes." }
    val key = md5(token)
    val iv = md5(key + token)
    return key to iv
  }

  /** Encrypts a JSON command string (with trailing 0x00 byte) using AES-128-CBC + PKCS7 padding. */
  fun encryptPayload(jsonPayload: String, token: ByteArray): ByteArray {
    val (key, iv) = deriveKeyIv(token)
    val plaintext = jsonPayload.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(plaintext)
  }

  /** Decrypts an AES-128-CBC payload and strips trailing 0x00 terminator bytes. */
  fun decryptPayload(ciphertext: ByteArray, token: ByteArray): String {
    val (key, iv) = deriveKeyIv(token)
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    val padded = cipher.doFinal(ciphertext)
    var end = padded.size
    while (end > 0 && padded[end - 1] == 0.toByte()) {
      end--
    }
    val raw = padded.copyOfRange(0, end).toString(Charsets.UTF_8)
    return sanitizeJsonQuirks(raw)
  }

  /** Builds a complete signed & encrypted miIO UDP command packet. */
  fun buildCommandPacket(
    deviceId: ByteArray,
    timestampSec: Long,
    token: ByteArray,
    jsonPayload: String,
  ): ByteArray {
    require(deviceId.size == 4) { "Device ID must be 4 bytes." }
    require(token.size == 16) { "Token must be 16 bytes." }

    val encrypted = encryptPayload(jsonPayload, token)
    val totalLength = HEADER_SIZE + encrypted.size
    val header16 = ByteArray(16)
    header16[0] = MAGIC_BYTE_0
    header16[1] = MAGIC_BYTE_1
    header16[2] = ((totalLength ushr 8) and 0xFF).toByte()
    header16[3] = (totalLength and 0xFF).toByte()
    // bytes 4..7 remain 0x00000000
    System.arraycopy(deviceId, 0, header16, 8, 4)
    writeUInt32BE(header16, 12, timestampSec)

    val checksum = md5(header16 + token + encrypted)
    val packet = ByteArray(totalLength)
    System.arraycopy(header16, 0, packet, 0, 16)
    System.arraycopy(checksum, 0, packet, 16, 16)
    System.arraycopy(encrypted, 0, packet, HEADER_SIZE, encrypted.size)
    return packet
  }

  /** Parses a 32-byte hello/discovery response from a miIO device. */
  fun parseHelloResponse(packet: ByteArray): HelloResponse {
    if (packet.size < HEADER_SIZE || packet[0] != MAGIC_BYTE_0 || packet[1] != MAGIC_BYTE_1) {
      throw MiioProtocolException("Invalid miIO hello response header.")
    }
    val deviceId = packet.copyOfRange(8, 12)
    val ts = readUInt32BE(packet, 12)
    val tokenSlice = packet.copyOfRange(16, 32)
    val allFf = tokenSlice.all { it == 0xFF.toByte() }
    val allZero = tokenSlice.all { it == 0x00.toByte() }
    return HelloResponse(
      deviceId = deviceId,
      timestampSec = ts,
      rawTokenHex = bytesToHex(tokenSlice),
      isTokenMasked = allFf || allZero,
    )
  }

  /** Verifies MD5 checksum and decrypts a command response packet. */
  fun parseCommandResponse(packet: ByteArray, token: ByteArray): CommandResponse {
    if (packet.size < HEADER_SIZE || packet[0] != MAGIC_BYTE_0 || packet[1] != MAGIC_BYTE_1) {
      throw MiioProtocolException("Invalid miIO command response header.")
    }
    val declaredLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
    if (declaredLength < HEADER_SIZE || declaredLength > packet.size) {
      throw MiioProtocolException("Truncated miIO packet (declared=$declaredLength, actual=${packet.size}).")
    }
    val header16 = packet.copyOfRange(0, 16)
    val receivedChecksum = packet.copyOfRange(16, 32)
    val encrypted = packet.copyOfRange(HEADER_SIZE, declaredLength)
    val expectedChecksum = md5(header16 + token + encrypted)

    if (!receivedChecksum.contentEquals(expectedChecksum)) {
      throw MiioInvalidTokenException("Checksum mismatch — please verify your 32-character device token.")
    }
    val deviceId = packet.copyOfRange(8, 12)
    val ts = readUInt32BE(packet, 12)
    val payloadJson = if (encrypted.isEmpty()) "{}" else decryptPayload(encrypted, token)
    return CommandResponse(deviceId = deviceId, timestampSec = ts, payloadJson = payloadJson)
  }

  fun hexToBytes(hex: String): ByteArray {
    require(hex.length % 2 == 0) { "Hex string length must be even." }
    return ByteArray(hex.length / 2) { index ->
      hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
  }

  fun bytesToHex(bytes: ByteArray): String =
    bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

  private fun md5(bytes: ByteArray): ByteArray =
    MessageDigest.getInstance("MD5").digest(bytes)

  private fun writeUInt32BE(dest: ByteArray, offset: Int, value: Long) {
    dest[offset] = ((value ushr 24) and 0xFF).toByte()
    dest[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    dest[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    dest[offset + 3] = (value and 0xFF).toByte()
  }

  private fun readUInt32BE(src: ByteArray, offset: Int): Long =
    ((src[offset].toLong() and 0xFF) shl 24) or
      ((src[offset + 1].toLong() and 0xFF) shl 16) or
      ((src[offset + 2].toLong() and 0xFF) shl 8) or
      (src[offset + 3].toLong() and 0xFF)

  private fun sanitizeJsonQuirks(raw: String): String =
    raw
      .replace(",\"result\":,", ",")
      .replace(",,", ",")
      .replace("\"value\":00", "\"value\":0")
}

open class MiioException(message: String, cause: Throwable? = null) : Exception(message, cause)

class MiioInvalidTokenException(message: String, cause: Throwable? = null) : MiioException(message, cause)

class MiioTimeoutException(message: String, cause: Throwable? = null) : MiioException(message, cause)

class MiioProtocolException(message: String, cause: Throwable? = null) : MiioException(message, cause)

class MiioDeviceException(val code: Int, message: String) : MiioException("Device error ($code): $message")
