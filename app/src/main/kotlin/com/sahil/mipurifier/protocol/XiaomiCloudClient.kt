package com.sahil.mipurifier.protocol

import com.sahil.mipurifier.data.XiaomiCloudSession
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

interface XiaomiCloudGateway {
  suspend fun startQrLogin(): CloudQrChallenge

  suspend fun pollQrLogin(challenge: CloudQrChallenge): XiaomiCloudSession

  suspend fun refreshSession(session: XiaomiCloudSession): XiaomiCloudSession

  suspend fun listDevices(
    session: XiaomiCloudSession,
    region: String? = null,
  ): List<CloudDeviceSummary>

  suspend fun executeEncryptedPost(
    session: XiaomiCloudSession,
    region: String,
    path: String,
    payloadJson: String,
  ): JsonObject
}

/**
 * Pure JDK/Android-SDK HTTP client for Xiaomi Passport (QR + passToken refresh)
 * and encrypted MIoT cloud APIs on api.io.mi.com.
 */
class HttpXiaomiCloudClient(
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val random: SecureRandom = SecureRandom(),
) : XiaomiCloudGateway {

  private val userAgent: String = XiaomiCloudCrypto.generateUserAgent(random)

  override suspend fun startQrLogin(): CloudQrChallenge = withContext(Dispatchers.IO) {
    val deviceId = XiaomiCloudCrypto.generateDeviceId(random)
    val initUrl = "https://account.xiaomi.com/longPolling/loginUrl" +
      "?_qrsize=480" +
      "&qs=${urlEncode("?sid=xiaomiio&_json=true")}" +
      "&callback=${urlEncode("https://sts.api.io.mi.com/sts")}" +
      "&_hasLogo=false" +
      "&sid=xiaomiio" +
      "&serviceParam=" +
      "&_locale=en_GB" +
      "&_dc=${clockMs()}"

    val res = executeHttpGet(
      url = initUrl,
      userAgent = userAgent,
      cookies = mapOf(
        "sdkVersion" to SDK_VERSION,
        "deviceId" to deviceId,
      ),
    )
    if (res.statusCode !in 200..299) {
      throw XiaomiCloudApiException(res.statusCode, "Unable to initialize Xiaomi login (HTTP ${res.statusCode})")
    }
    val challenge = XiaomiCloudParsers.parseQrLoginInit(res.bodyText, deviceId = deviceId, userAgent = userAgent)
    val qrBytes = runCatching { downloadBytes(challenge.qrUrl, challenge.userAgent) }.getOrNull()
    challenge.copy(qrImageBytes = qrBytes)
  }

  override suspend fun pollQrLogin(challenge: CloudQrChallenge): XiaomiCloudSession =
    withContext(Dispatchers.IO) {
      val deadlineMs = clockMs() + (challenge.timeoutSeconds.coerceAtLeast(30) * 1000L)
      val baseCookies = mutableMapOf(
        "sdkVersion" to SDK_VERSION,
        "deviceId" to challenge.deviceId,
      )

      var loginResponse: HttpResponseData? = null
      while (clockMs() < deadlineMs) {
        coroutineContext.ensureActive()
        try {
          val res = executeHttpGet(
            url = challenge.longPollingUrl,
            userAgent = challenge.userAgent,
            cookies = baseCookies,
            readTimeoutMs = LONG_POLL_READ_TIMEOUT_MS,
          )
          baseCookies.putAll(res.cookies)
          if (res.statusCode == 200) {
            loginResponse = res
            break
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (_: SocketTimeoutException) {
          // Expected while waiting for the user to approve the QR / browser login.
        }
      }

      val finalRes = loginResponse
        ?: throw XiaomiCloudApiException(-1, "Xiaomi sign-in timed out. Tap Sign in to generate a new link.")

      finalizeLoginSession(
        responseText = finalRes.bodyText,
        userAgent = challenge.userAgent,
        deviceId = challenge.deviceId,
        cookies = baseCookies,
        existingCountry = "",
      )
    }

  override suspend fun refreshSession(session: XiaomiCloudSession): XiaomiCloudSession =
    withContext(Dispatchers.IO) {
      if (session.passToken.isBlank() || session.userId.isBlank()) {
        throw XiaomiCloudAuthExpiredException("Missing Xiaomi passToken — please sign in again in Settings")
      }
      val cookies = linkedMapOf(
        "sdkVersion" to SDK_VERSION,
        "deviceId" to session.deviceId.ifBlank { XiaomiCloudCrypto.generateDeviceId(random) },
        "userId" to session.userId,
        "passToken" to session.passToken,
      ).apply {
        if (session.cUserId.isNotBlank()) put("cUserId", session.cUserId)
      }

      val res = executeHttpGet(
        url = "https://account.xiaomi.com/pass/serviceLogin?sid=xiaomiio&_json=true",
        userAgent = userAgent,
        cookies = cookies,
      )
      cookies.putAll(res.cookies)
      if (res.statusCode == 401 || res.statusCode == 403) {
        throw XiaomiCloudAuthExpiredException("Xiaomi Cloud session expired (HTTP ${res.statusCode})")
      }
      if (res.statusCode !in 200..299) {
        throw XiaomiCloudApiException(res.statusCode, "Xiaomi Cloud login refresh failed (HTTP ${res.statusCode})")
      }

      finalizeLoginSession(
        responseText = res.bodyText,
        userAgent = userAgent,
        deviceId = cookies.getValue("deviceId"),
        cookies = cookies,
        existingCountry = session.country,
        fallbackPassToken = session.passToken,
      )
    }

  override suspend fun listDevices(
    session: XiaomiCloudSession,
    region: String?,
  ): List<CloudDeviceSummary> = coroutineScope {
    val cleanRegion = region?.trim()?.lowercase().orEmpty()
    val servers = if (cleanRegion.isNotEmpty() && cleanRegion != "auto") {
      listOf(cleanRegion)
    } else {
      XiaomiCloudCrypto.SERVERS
    }

    val results = servers.map { server ->
      async(Dispatchers.IO) {
        runCatching { fetchDevicesForServer(session, server) }
      }
    }.awaitAll()

    val firstAuthFailure = results.firstNotNullOfOrNull { it.exceptionOrNull() as? XiaomiCloudAuthExpiredException }
    val allDevices = results.mapNotNull { it.getOrNull() }.flatten()
    if (allDevices.isEmpty() && firstAuthFailure != null) {
      throw firstAuthFailure
    }

    val distinct = linkedMapOf<String, CloudDeviceSummary>()
    for (device in allDevices) {
      distinct["${device.server}:${device.did}"] = device
    }
    distinct.values.sortedWith(
      compareByDescending<CloudDeviceSummary> { it.isAirPurifier }
        .thenByDescending { it.isOnline }
        .thenBy { it.name.lowercase() }
    )
  }

  private suspend fun fetchDevicesForServer(
    session: XiaomiCloudSession,
    server: String,
  ): List<CloudDeviceSummary> {
    val homesJson = executeEncryptedPost(
      session = session,
      region = server,
      path = "/v2/homeroom/gethome",
      payloadJson = """{"fg":true,"fetch_share":true,"fetch_share_dev":true,"limit":300,"app_ver":7}""",
    )
    val ownerFallback = session.userId.toLongOrNull() ?: 0L
    val homes = LinkedHashSet<CloudHomeRef>().apply {
      addAll(XiaomiCloudParsers.parseHomes(homesJson, ownerFallback))
    }

    val sharedRes = runCatching {
      executeEncryptedPost(
        session = session,
        region = server,
        path = "/v2/user/get_device_cnt",
        payloadJson = """{"fetch_own":true,"fetch_share":true}""",
      )
    }.getOrNull()
    if (sharedRes != null) {
      homes.addAll(XiaomiCloudParsers.parseSharedHomes(sharedRes))
    }

    val devices = mutableListOf<CloudDeviceSummary>()
    for (home in homes) {
      val listPayload = buildJsonObject {
        put("home_owner", home.ownerId)
        put("home_id", home.homeId)
        put("limit", 200)
        put("get_split_device", true)
        put("support_smart_home", true)
      }.toString()
      val devJson = executeEncryptedPost(
        session = session,
        region = server,
        path = "/v2/home/home_device_list",
        payloadJson = listPayload,
      )
      devices.addAll(XiaomiCloudParsers.parseDeviceList(devJson, server = server))
    }
    return devices
  }

  override suspend fun executeEncryptedPost(
    session: XiaomiCloudSession,
    region: String,
    path: String,
    payloadJson: String,
  ): JsonObject = withContext(Dispatchers.IO) {
    val cleanPath = if (path.startsWith("/")) path else "/$path"
    val fullUrl = XiaomiCloudCrypto.apiBaseUrl(region) + cleanPath
    val randomBytes = ByteArray(8).also { random.nextBytes(it) }
    val nonce = XiaomiCloudCrypto.generateNonce(clockMs(), randomBytes)
    val signedNonce = XiaomiCloudCrypto.signedNonce(session.ssecurity, nonce)
    val fields = XiaomiCloudCrypto.generateEncryptedParams(
      url = fullUrl,
      signedNonceBase64 = signedNonce,
      nonceBase64 = nonce,
      ssecurityBase64 = session.ssecurity,
      payloadJson = payloadJson,
      method = "POST",
    )
    val formBody = fields.entries.joinToString("&") { (k, v) ->
      "${urlEncode(k)}=${urlEncode(v)}"
    }

    val cookies = mapOf(
      "userId" to session.userId,
      "yetAnotherServiceToken" to session.serviceToken,
      "serviceToken" to session.serviceToken,
      "locale" to "en_GB",
      "timezone" to "GMT+00:00",
      "is_daylight" to "0",
      "dst_offset" to "0",
      "channel" to "MI_APP_STORE",
    )

    val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      connectTimeout = DEFAULT_TIMEOUT_MS
      readTimeout = DEFAULT_TIMEOUT_MS
      doOutput = true
      setRequestProperty("Accept-Encoding", "identity")
      setRequestProperty("User-Agent", userAgent)
      setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
      setRequestProperty("x-xiaomi-protocal-flag-cli", "PROTOCAL-HTTP2")
      setRequestProperty("MIOT-ENCRYPT-ALGORITHM", "ENCRYPT-RC4")
      setRequestProperty("Cookie", formatCookieHeader(cookies))
    }

    val (status, rawText) = try {
      conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      code to stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    } finally {
      conn.disconnect()
    }

    if (status == 401 || status == 403) {
      throw XiaomiCloudAuthExpiredException("Xiaomi Cloud session expired (HTTP $status)")
    }
    if (status !in 200..299) {
      throw XiaomiCloudApiException(status, "Xiaomi Cloud request failed (HTTP $status)")
    }

    val plainJson = if (rawText.trimStart().startsWith("{")) {
      rawText
    } else {
      runCatching { XiaomiCloudCrypto.decryptRc4(signedNonce, rawText) }.getOrElse { ex ->
        throw XiaomiCloudAuthExpiredException("Unable to decrypt Xiaomi Cloud response — session may be invalid", ex)
      }
    }
    XiaomiCloudParsers.parseCloudResponse(plainJson)
  }

  private fun finalizeLoginSession(
    responseText: String,
    userAgent: String,
    deviceId: String,
    cookies: MutableMap<String, String>,
    existingCountry: String,
    fallbackPassToken: String = "",
  ): XiaomiCloudSession {
    return when (val step = XiaomiCloudParsers.parseLoginResult(responseText)) {
      is CloudLoginStepResult.RequiresInteractiveLogin -> {
        throw XiaomiCloudAuthExpiredException(step.reason)
      }
      is CloudLoginStepResult.Success -> {
        val locationCookies = followLocationForCookies(step.location, userAgent, cookies)
        val serviceToken = locationCookies["serviceToken"]
          ?: locationCookies["yetAnotherServiceToken"]
          ?: throw XiaomiCloudAuthExpiredException("Xiaomi did not issue a serviceToken")
        val finalPassToken = step.passToken.ifBlank {
          locationCookies["passToken"].orEmpty().ifBlank { fallbackPassToken }
        }
        val finalUserId = step.userId.ifBlank { locationCookies["userId"].orEmpty() }
        val finalCUserId = step.cUserId.ifBlank { locationCookies["cUserId"].orEmpty() }
        XiaomiCloudSession(
          userId = finalUserId,
          cUserId = finalCUserId,
          passToken = finalPassToken,
          ssecurity = step.ssecurity,
          serviceToken = serviceToken,
          deviceId = deviceId,
          country = existingCountry,
          savedAtEpochMs = clockMs(),
          needsReauth = false,
        )
      }
    }
  }

  private fun followLocationForCookies(
    initialLocation: String,
    userAgent: String,
    jar: MutableMap<String, String>,
  ): MutableMap<String, String> {
    var currentUrl = initialLocation
    repeat(MAX_REDIRECTS) {
      val res = executeHttpGet(
        url = currentUrl,
        userAgent = userAgent,
        cookies = jar,
        extraHeaders = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
        followRedirects = false,
      )
      jar.putAll(res.cookies)
      if (res.statusCode in listOf(301, 302, 303, 307, 308)) {
        val next = res.locationHeader ?: return jar
        currentUrl = URL(URL(currentUrl), next).toString()
      } else {
        return jar
      }
    }
    return jar
  }

  private fun downloadBytes(urlString: String, userAgent: String): ByteArray {
    val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = DEFAULT_TIMEOUT_MS
      readTimeout = DEFAULT_TIMEOUT_MS
      setRequestProperty("User-Agent", userAgent)
    }
    return try {
      if (conn.responseCode !in 200..299) {
        throw IOException("HTTP ${conn.responseCode} downloading QR image")
      }
      conn.inputStream.use { it.readBytes() }
    } finally {
      conn.disconnect()
    }
  }

  private fun executeHttpGet(
    url: String,
    userAgent: String,
    cookies: Map<String, String> = emptyMap(),
    extraHeaders: Map<String, String> = emptyMap(),
    readTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    followRedirects: Boolean = true,
  ): HttpResponseData {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      instanceFollowRedirects = followRedirects
      connectTimeout = DEFAULT_TIMEOUT_MS
      readTimeout = readTimeoutMs
      setRequestProperty("User-Agent", userAgent)
      if (cookies.isNotEmpty()) {
        setRequestProperty("Cookie", formatCookieHeader(cookies))
      }
      for ((k, v) in extraHeaders) {
        setRequestProperty(k, v)
      }
    }
    return try {
      val status = conn.responseCode
      val stream = if (status in 200..299) conn.inputStream else conn.errorStream
      val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
      val parsedCookies = parseSetCookieHeaders(conn.headerFields)
      val loc = conn.headerFields.entries
        .firstOrNull { it.key.equals("Location", ignoreCase = true) }
        ?.value?.firstOrNull()
      HttpResponseData(status, body, parsedCookies, loc)
    } finally {
      conn.disconnect()
    }
  }

  private fun parseSetCookieHeaders(headerFields: Map<String?, List<String>>): Map<String, String> {
    val out = linkedMapOf<String, String>()
    for ((key, values) in headerFields) {
      if (!key.equals("Set-Cookie", ignoreCase = true)) continue
      for (rawCookie in values) {
        val pair = rawCookie.substringBefore(';').trim()
        val eqIdx = pair.indexOf('=')
        if (eqIdx <= 0) continue
        val name = pair.substring(0, eqIdx).trim()
        val value = pair.substring(eqIdx + 1).trim()
        if (name.isNotEmpty() && value.isNotEmpty() && !value.equals("deleted", ignoreCase = true)) {
          out[name] = value
        }
      }
    }
    return out
  }

  private fun formatCookieHeader(cookies: Map<String, String>): String =
    cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }

  private fun urlEncode(value: String): String =
    URLEncoder.encode(value, "UTF-8")

  private data class HttpResponseData(
    val statusCode: Int,
    val bodyText: String,
    val cookies: Map<String, String>,
    val locationHeader: String?,
  )

  companion object {
    private const val SDK_VERSION = "accountsdk-18.8.15"
    private const val DEFAULT_TIMEOUT_MS = 10_000
    private const val LONG_POLL_READ_TIMEOUT_MS = 12_000
    private const val MAX_REDIRECTS = 5
  }
}
