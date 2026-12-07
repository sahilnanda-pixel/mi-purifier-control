package com.sahil.mipurifier.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiioPacketTest {

  private val sampleTokenHex = "0123456789abcdef0123456789abcdef"
  private val sampleTokenBytes = MiioPacket.parseTokenHex(sampleTokenHex)
  private val sampleDeviceId = MiioPacket.hexToBytes("048f3a12")

  @Test
  fun parseTokenHex_normalizesSeparatorsAndCase() {
    val parsed = MiioPacket.parseTokenHex(" 0123-4567-89AB-CDEF:0123 4567 89ab cdef ")
    assertArrayEquals(sampleTokenBytes, parsed)
  }

  @Test(expected = IllegalArgumentException::class)
  fun parseTokenHex_rejectsWrongLength() {
    MiioPacket.parseTokenHex("01234567")
  }

  @Test
  fun commandPacket_roundTripSucceedsAndMatchesLength() {
    val payload = """{"id":42,"method":"miIO.info","params":[]}"""
    val packet = MiioPacket.buildCommandPacket(
      deviceId = sampleDeviceId,
      timestampSec = 1_700_000_123L,
      token = sampleTokenBytes,
      jsonPayload = payload,
    )

    assertEquals(0x21.toByte(), packet[0])
    assertEquals(0x31.toByte(), packet[1])
    val declaredLen = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
    assertEquals(packet.size, declaredLen)

    val parsed = MiioPacket.parseCommandResponse(packet, sampleTokenBytes)
    assertArrayEquals(sampleDeviceId, parsed.deviceId)
    assertEquals(1_700_000_123L, parsed.timestampSec)
    assertEquals(payload, parsed.payloadJson)
  }

  @Test(expected = MiioInvalidTokenException::class)
  fun parseCommandResponse_wrongTokenThrowsInvalidToken() {
    val packet = MiioPacket.buildCommandPacket(
      deviceId = sampleDeviceId,
      timestampSec = 100L,
      token = sampleTokenBytes,
      jsonPayload = """{"id":1,"result":"ok"}""",
    )
    val wrongToken = MiioPacket.parseTokenHex("ffffffffffffffffffffffffffffffff")
    MiioPacket.parseCommandResponse(packet, wrongToken)
  }

  @Test
  fun parseHelloResponse_detectsMaskedAndExposedTokens() {
    val maskedPacket = MiioPacket.hexToBytes(
      "2131002000000000048f3a1200000100ffffffffffffffffffffffffffffffff"
    )
    val masked = MiioPacket.parseHelloResponse(maskedPacket)
    assertArrayEquals(sampleDeviceId, masked.deviceId)
    assertEquals(256L, masked.timestampSec)
    assertTrue(masked.isTokenMasked)

    val exposedPacket = MiioPacket.hexToBytes(
      "2131002000000000048f3a12000001000123456789abcdef0123456789abcdef"
    )
    val exposed = MiioPacket.parseHelloResponse(exposedPacket)
    assertFalse(exposed.isTokenMasked)
    assertEquals(sampleTokenHex, exposed.rawTokenHex)
  }
}
