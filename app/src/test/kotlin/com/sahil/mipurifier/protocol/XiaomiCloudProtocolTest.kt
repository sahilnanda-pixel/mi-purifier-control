package com.sahil.mipurifier.protocol

import com.sahil.mipurifier.data.CloudSessionStore
import com.sahil.mipurifier.data.XiaomiCloudSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class XiaomiCloudProtocolTest {

  @Test
  fun crypto_matchesPyCryptodomeAndTokenExtractorVectors() {
    val ssecurity = "MDEyMzQ1Njc4OWFiY2RlZg=="
    val rand8 = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    val nonce = XiaomiCloudCrypto.generateNonce(millis = 1796700000000L, randomBytes = rand8)
    assertEquals("AQIDBAUGBwgByOyo", nonce)

    val signedNonce = XiaomiCloudCrypto.signedNonce(ssecurity, nonce)
    assertEquals("aRrngfh4aXu5HWlVLpmP8fA3vuqAO5r32XQRkIZ2k6k=", signedNonce)

    val url = "https://in.api.io.mi.com/app/miotspec/prop/get"
    val dataJson = """{"params":[{"did":"123456","siid":2,"piid":2}]}"""
    val fields = XiaomiCloudCrypto.generateEncryptedParams(
      url = url,
      signedNonceBase64 = signedNonce,
      nonceBase64 = nonce,
      ssecurityBase64 = ssecurity,
      payloadJson = dataJson,
      method = "POST",
    )

    assertEquals("fFslOYIvnHl3mPysWVtMkAU9H3DlnC441NzsfuPnZFrwePNGFySdkABhn27bsuo=", fields["data"])
    assertEquals("UUBtPbIIhVoG0/eGSXsQkEhAeDji2n87mMarYQ==", fields["rc4_hash__"])
    assertEquals("JnXugJfUCAR/gbm2Kp1YOTe+h5Q=", fields["signature"])
    assertEquals(ssecurity, fields["ssecurity"])
    assertEquals(nonce, fields["_nonce"])

    val decrypted = XiaomiCloudCrypto.decryptRc4(
      signedNonceBase64 = signedNonce,
      cipherBase64 = "fFs2N5Qr0zBljoWlHkxQmFMlBxqsjX5khtz6fqG8PgrndONGFyedkABhn26KzecAYEDGH/9aa9T/gvlI6xRGXeW1u36LskGZtt89Maay",
    )
    assertEquals("""{"code":0,"result":[{"did":"123456","siid":2,"piid":2,"value":true,"code":0}]}""", decrypted)
  }

  @Test
  fun parsers_handleQrInitLoginDeviceListAndAuthErrors() {
    val qrRaw = """&&&START&&&{"loginUrl":"https://in.account.xiaomi.com/longPolling/login?t=1","qr":"https://account.xiaomi.com/pass/qr/login?t=1","lp":"https://in.lp.account.xiaomi.com/lp/s?k=1","timeout":300,"code":0}"""
    val challenge = XiaomiCloudParsers.parseQrLoginInit(qrRaw, deviceId = "abcdef", userAgent = "ua")
    assertEquals("https://in.account.xiaomi.com/longPolling/login?t=1", challenge.loginUrl)
    assertEquals("https://in.lp.account.xiaomi.com/lp/s?k=1", challenge.longPollingUrl)
    assertEquals(300, challenge.timeoutSeconds)

    val loginSuccess = XiaomiCloudParsers.parseLoginResult(
      """&&&START&&&{"userId":"998877","cUserId":"c123","ssecurity":"ssecVal123","passToken":"passTok","location":"https://sts.api.io.mi.com/sts?d=1"}"""
    )
    assertTrue(loginSuccess is CloudLoginStepResult.Success)
    loginSuccess as CloudLoginStepResult.Success
    assertEquals("998877", loginSuccess.userId)
    assertEquals("passTok", loginSuccess.passToken)

    val signRequired = XiaomiCloudParsers.parseLoginResult(
      """&&&START&&&{"_sign":"abc","code":70016}"""
    )
    assertTrue(signRequired is CloudLoginStepResult.RequiresInteractiveLogin)

    val devicesObj = XiaomiCloudParsers.parseCloudResponse(
      """{"code":0,"result":{"device_info":[{"did":"412345","name":"Bedroom Purifier","model":"zhimi.airpurifier.mb3","localip":"192.168.1.4","token":"0123456789ABCDEF0123456789abcdef","mac":"AA:BB:CC:DD:EE:FF","isOnline":true},{"did":"ble1","name":"Sensor","model":"miaomiaoce.sensor_ht.t2"}]}}"""
    )
    val parsedDevices = XiaomiCloudParsers.parseDeviceList(devicesObj, server = "in")
    assertEquals(2, parsedDevices.size)
    assertTrue(parsedDevices[0].isAirPurifier)
    assertEquals("0123456789abcdef0123456789abcdef", parsedDevices[0].token)
    assertFalse(parsedDevices[1].isAirPurifier)

    try {
      XiaomiCloudParsers.parseCloudResponse("""{"code":401,"message":"unauthorized"}""")
      fail("Expected auth expired exception")
    } catch (_: XiaomiCloudAuthExpiredException) {
      // Expected
    }
  }

  @Test
  fun sessionManager_silentlyRefreshesExpiredServiceTokenWithPassToken() = runTest {
    val store = InMemoryCloudSessionStore(
      XiaomiCloudSession(
        userId = "1001",
        cUserId = "c1001",
        passToken = "pass-1",
        ssecurity = "ssec-old",
        serviceToken = "svc-old",
        deviceId = "devabc",
        country = "in",
      )
    )
    val gateway = FakeXiaomiCloudGateway(
      nextRefreshResult = { session ->
        assertEquals("pass-1", session.passToken)
        assertEquals("1001", session.userId)
        assertEquals("devabc", session.deviceId)
        session.copy(
          passToken = "pass-2",
          ssecurity = "ssec-new",
          serviceToken = "svc-new",
        )
      }
    )
    val manager = XiaomiCloudSessionManager(cloudApi = gateway, sessionStore = store)

    var calls = 0
    val output = manager.withAuthenticatedSession { session ->
      calls++
      if (session.serviceToken == "svc-old") {
        throw XiaomiCloudAuthExpiredException("serviceToken expired")
      }
      session.serviceToken
    }

    assertEquals("svc-new", output)
    assertEquals(2, calls)
    assertEquals(1, gateway.refreshCalls)
    assertEquals("svc-new", store.load()?.serviceToken)
    assertEquals("pass-2", store.load()?.passToken)
    val auth = manager.authState.value as CloudAuthState.SignedIn
    assertFalse(auth.needsReauth)
  }

  @Test
  fun sessionManager_marksNeedsReauthWhenPassTokenAlsoExpiresAndAvoidsRetryStorm() = runTest {
    val store = InMemoryCloudSessionStore(
      XiaomiCloudSession(
        userId = "1001",
        passToken = "pass-dead",
        ssecurity = "ssec-old",
        serviceToken = "svc-old",
        deviceId = "devabc",
        country = "in",
      )
    )
    val gateway = FakeXiaomiCloudGateway(
      nextRefreshResult = {
        throw XiaomiCloudAuthExpiredException("passToken expired")
      }
    )
    val manager = XiaomiCloudSessionManager(cloudApi = gateway, sessionStore = store)

    try {
      manager.withAuthenticatedSession { throw XiaomiCloudAuthExpiredException("expired") }
      fail("Expected auth expired")
    } catch (_: XiaomiCloudAuthExpiredException) {
      // Expected
    }

    // Second call fails fast locally without calling Xiaomi again.
    try {
      manager.withAuthenticatedSession { "should-not-run" }
      fail("Expected fail-fast auth expired")
    } catch (_: XiaomiCloudAuthExpiredException) {
      // Expected
    }

    assertEquals(1, gateway.refreshCalls)
    val auth = manager.authState.value as CloudAuthState.SignedIn
    assertTrue(auth.needsReauth)
    assertTrue(store.load()?.needsReauth == true)
  }

  private class InMemoryCloudSessionStore(
    private var current: XiaomiCloudSession? = null,
  ) : CloudSessionStore {
    override fun load(): XiaomiCloudSession? = current
    override fun save(session: XiaomiCloudSession) {
      current = session
    }
    override fun clear() {
      current = null
    }
  }

  private class FakeXiaomiCloudGateway(
    private val nextRefreshResult: suspend (XiaomiCloudSession) -> XiaomiCloudSession,
  ) : XiaomiCloudGateway {
    var refreshCalls = 0

    override suspend fun startQrLogin(): CloudQrChallenge =
      error("unused in session refresh test")

    override suspend fun pollQrLogin(challenge: CloudQrChallenge): XiaomiCloudSession =
      error("unused in session refresh test")

    override suspend fun refreshSession(session: XiaomiCloudSession): XiaomiCloudSession {
      refreshCalls++
      return nextRefreshResult(session)
    }

    override suspend fun listDevices(session: XiaomiCloudSession, region: String?): List<CloudDeviceSummary> =
      emptyList()

    override suspend fun executeEncryptedPost(
      session: XiaomiCloudSession,
      region: String,
      path: String,
      payloadJson: String,
    ): JsonObject = buildJsonObject { put("code", 0) }
  }
}
