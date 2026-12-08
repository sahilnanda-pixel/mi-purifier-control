package com.sahil.mipurifier.protocol

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class XiaomiCloudAuthExpiredException(message: String, cause: Throwable? = null) :
  MiioException(message, cause)

class XiaomiCloudApiException(val code: Int, message: String, cause: Throwable? = null) :
  MiioException(message, cause)

data class CloudQrChallenge(
  val qrUrl: String,
  val loginUrl: String,
  val longPollingUrl: String,
  val timeoutSeconds: Int,
  val deviceId: String,
  val userAgent: String,
  val qrImageBytes: ByteArray? = null,
) {
  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is CloudQrChallenge) return false
    return qrUrl == other.qrUrl &&
      loginUrl == other.loginUrl &&
      longPollingUrl == other.longPollingUrl &&
      timeoutSeconds == other.timeoutSeconds &&
      deviceId == other.deviceId &&
      userAgent == other.userAgent &&
      qrImageBytes.contentEquals(other.qrImageBytes)
  }

  override fun hashCode(): Int {
    var result = qrUrl.hashCode()
    result = 31 * result + loginUrl.hashCode()
    result = 31 * result + longPollingUrl.hashCode()
    result = 31 * result + timeoutSeconds
    result = 31 * result + deviceId.hashCode()
    result = 31 * result + userAgent.hashCode()
    result = 31 * result + (qrImageBytes?.contentHashCode() ?: 0)
    return result
  }
}

data class CloudHomeRef(
  val homeId: Long,
  val ownerId: Long,
)

data class CloudDeviceSummary(
  val did: String,
  val name: String,
  val model: String,
  val localIp: String,
  val token: String,
  val mac: String,
  val isOnline: Boolean,
  val server: String,
) {
  val isAirPurifier: Boolean
    get() = model.contains("airpurifier", ignoreCase = true) ||
      model.contains("airp", ignoreCase = true)
}

sealed interface CloudLoginStepResult {
  data class Success(
    val userId: String,
    val cUserId: String,
    val ssecurity: String,
    val passToken: String,
    val location: String,
  ) : CloudLoginStepResult

  data class RequiresInteractiveLogin(val reason: String) : CloudLoginStepResult
}

/**
 * Pure Kotlin RC4 stream cipher with initial 1024-byte keystream drop (RC4-drop1024),
 * matching PyCryptodome's ARC4 drop convention used by Xiaomi Cloud endpoints.
 */
class Rc4Cipher private constructor(key: ByteArray, dropBytes: Int) {
  private val s = IntArray(256) { it }
  private var i = 0
  private var j = 0

  init {
    require(key.isNotEmpty()) { "RC4 key must not be empty" }
    var jInit = 0
    for (idx in 0 until 256) {
      jInit = (jInit + s[idx] + (key[idx % key.size].toInt() and 0xFF)) and 0xFF
      val tmp = s[idx]
      s[idx] = s[jInit]
      s[jInit] = tmp
    }
    repeat(dropBytes) { nextKeyByte() }
  }

  fun transform(input: ByteArray): ByteArray {
    val out = ByteArray(input.size)
    for (idx in input.indices) {
      out[idx] = ((input[idx].toInt() and 0xFF) xor nextKeyByte()).toByte()
    }
    return out
  }

  private fun nextKeyByte(): Int {
    i = (i + 1) and 0xFF
    j = (j + s[i]) and 0xFF
    val tmp = s[i]
    s[i] = s[j]
    s[j] = tmp
    return s[(s[i] + s[j]) and 0xFF]
  }

  companion object {
    private const val XIAOMI_RC4_DROP_BYTES = 1024

    fun drop1024(key: ByteArray): Rc4Cipher = Rc4Cipher(key, XIAOMI_RC4_DROP_BYTES)
  }
}

/**
 * Cryptographic signing, nonce generation, and RC4 payload encryption helpers for api.io.mi.com.
 */
object XiaomiCloudCrypto {
  val SERVERS = listOf("in", "sg", "cn", "de", "us", "ru", "tw", "i2")

  fun apiBaseUrl(country: String): String {
    val clean = country.trim().lowercase()
    val prefix = if (clean.isEmpty() || clean == "cn") "" else "$clean."
    return "https://${prefix}api.io.mi.com/app"
  }

  fun generateDeviceId(random: SecureRandom = SecureRandom()): String =
    buildString(6) {
      repeat(6) { append(('a' + random.nextInt(26))) }
    }

  fun generateUserAgent(random: SecureRandom = SecureRandom()): String {
    val lower = buildString(18) { repeat(18) { append(('a' + random.nextInt(26))) } }
    val upper = buildString(13) { repeat(13) { append(('A' + random.nextInt(5))) } }
    return "$lower-$upper APP/com.xiaomi.mihome APPV/10.5.201"
  }

  fun generateNonce(millis: Long, randomBytes: ByteArray): String {
    require(randomBytes.size == 8) { "Nonce requires 8 random bytes" }
    val minutes = millis / 60_000L
    val out = ByteArray(12)
    System.arraycopy(randomBytes, 0, out, 0, 8)
    out[8] = ((minutes ushr 24) and 0xFF).toByte()
    out[9] = ((minutes ushr 16) and 0xFF).toByte()
    out[10] = ((minutes ushr 8) and 0xFF).toByte()
    out[11] = (minutes and 0xFF).toByte()
    return Base64.getEncoder().encodeToString(out)
  }

  fun signedNonce(ssecurityBase64: String, nonceBase64: String): String {
    val decoder = Base64.getDecoder()
    val ssecBytes = decoder.decode(ssecurityBase64)
    val nonceBytes = decoder.decode(nonceBase64)
    val digest = MessageDigest.getInstance("SHA-256").apply {
      update(ssecBytes)
      update(nonceBytes)
    }.digest()
    return Base64.getEncoder().encodeToString(digest)
  }

  fun generateEncSignature(
    url: String,
    method: String,
    signedNonceBase64: String,
    orderedParams: List<Pair<String, String>>,
  ): String {
    val comIdx = url.indexOf(".com")
    val afterCom = if (comIdx >= 0) url.substring(comIdx + 4) else url
    val strippedPath = if (afterCom.startsWith("/app/")) afterCom.removePrefix("/app") else afterCom
    val parts = buildList {
      add(method.uppercase())
      add(strippedPath)
      for ((k, v) in orderedParams) {
        add("$k=$v")
      }
      add(signedNonceBase64)
    }
    val sha1 = MessageDigest.getInstance("SHA-1")
      .digest(parts.joinToString("&").toByteArray(Charsets.UTF_8))
    return Base64.getEncoder().encodeToString(sha1)
  }

  fun encryptRc4(signedNonceBase64: String, plainUtf8: String): String {
    val key = Base64.getDecoder().decode(signedNonceBase64)
    val encrypted = Rc4Cipher.drop1024(key).transform(plainUtf8.toByteArray(Charsets.UTF_8))
    return Base64.getEncoder().encodeToString(encrypted)
  }

  fun decryptRc4(signedNonceBase64: String, cipherBase64: String): String {
    val key = Base64.getDecoder().decode(signedNonceBase64)
    val cipherBytes = Base64.getDecoder().decode(cipherBase64.trim())
    val plain = Rc4Cipher.drop1024(key).transform(cipherBytes)
    return plain.toString(Charsets.UTF_8)
  }

  fun generateEncryptedParams(
    url: String,
    signedNonceBase64: String,
    nonceBase64: String,
    ssecurityBase64: String,
    payloadJson: String,
    method: String = "POST",
  ): LinkedHashMap<String, String> {
    val plainParams = mutableListOf("data" to payloadJson)
    val rc4Hash = generateEncSignature(url, method, signedNonceBase64, plainParams)
    plainParams.add("rc4_hash__" to rc4Hash)

    val encryptedPairs = plainParams.map { (k, v) -> k to encryptRc4(signedNonceBase64, v) }
    val signature = generateEncSignature(url, method, signedNonceBase64, encryptedPairs)

    return linkedMapOf<String, String>().apply {
      for ((k, v) in encryptedPairs) {
        put(k, v)
      }
      put("signature", signature)
      put("ssecurity", ssecurityBase64)
      put("_nonce", nonceBase64)
    }
  }
}

/** Parsers for Xiaomi Passport QR / serviceLogin responses and api.io.mi.com JSON envelopes. */
object XiaomiCloudParsers {
  private val json = Json { ignoreUnknownKeys = true }

  fun stripStartPrefix(raw: String): String =
    raw.trim().removePrefix("&&&START&&&").trim()

  fun parseQrLoginInit(
    raw: String,
    deviceId: String,
    userAgent: String,
  ): CloudQrChallenge {
    val obj = json.parseToJsonElement(stripStartPrefix(raw)).jsonObject
    val qrUrl = obj["qr"]?.jsonPrimitive?.content
      ?: throw XiaomiCloudApiException(-1, "Xiaomi login response missing QR URL")
    val loginUrl = obj["loginUrl"]?.jsonPrimitive?.content ?: qrUrl
    val lpUrl = obj["lp"]?.jsonPrimitive?.content
      ?: throw XiaomiCloudApiException(-1, "Xiaomi login response missing polling URL")
    val timeout = obj["timeout"]?.jsonPrimitive?.intOrNull ?: 300
    return CloudQrChallenge(
      qrUrl = qrUrl,
      loginUrl = loginUrl,
      longPollingUrl = lpUrl,
      timeoutSeconds = timeout,
      deviceId = deviceId,
      userAgent = userAgent,
    )
  }

  fun parseLoginResult(raw: String): CloudLoginStepResult {
    val obj = json.parseToJsonElement(stripStartPrefix(raw)).jsonObject
    val ssecurity = obj["ssecurity"]?.jsonPrimitive?.content.orEmpty()
    val location = obj["location"]?.jsonPrimitive?.content.orEmpty()
    if (ssecurity.length > 4 && location.isNotBlank()) {
      val userId = obj["userId"]?.jsonPrimitive?.content.orEmpty()
      val cUserId = obj["cUserId"]?.jsonPrimitive?.content.orEmpty()
      val passToken = obj["passToken"]?.jsonPrimitive?.content.orEmpty()
      return CloudLoginStepResult.Success(
        userId = userId,
        cUserId = cUserId,
        ssecurity = ssecurity,
        passToken = passToken,
        location = location,
      )
    }
    val code = obj["code"]?.jsonPrimitive?.intOrNull
    val desc = obj["desc"]?.jsonPrimitive?.content ?: obj["description"]?.jsonPrimitive?.content
    val reason = when {
      obj.containsKey("_sign") -> "Session requires interactive Xiaomi sign-in"
      desc != null -> "$desc (code ${code ?: -1})"
      else -> "Xiaomi login verification required"
    }
    return CloudLoginStepResult.RequiresInteractiveLogin(reason)
  }

  fun parseHomes(rawObj: JsonObject, fallbackOwnerId: Long): List<CloudHomeRef> {
    val result = rawObj["result"] as? JsonObject ?: return emptyList()
    val list = result["homelist"] as? JsonArray ?: return emptyList()
    return list.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val id = obj["id"]?.jsonPrimitive?.content?.toLongOrNull()
        ?: obj["id"]?.jsonPrimitive?.longOrNull
        ?: return@mapNotNull null
      val owner = obj["uid"]?.jsonPrimitive?.longOrNull
        ?: obj["uid"]?.jsonPrimitive?.content?.toLongOrNull()
        ?: fallbackOwnerId
      CloudHomeRef(homeId = id, ownerId = owner)
    }
  }

  fun parseSharedHomes(rawObj: JsonObject): List<CloudHomeRef> {
    val result = rawObj["result"] as? JsonObject ?: return emptyList()
    val share = result["share"] as? JsonObject ?: return emptyList()
    val families = share["share_family"] as? JsonArray ?: return emptyList()
    return families.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val homeId = obj["home_id"]?.jsonPrimitive?.longOrNull
        ?: obj["home_id"]?.jsonPrimitive?.content?.toLongOrNull()
        ?: return@mapNotNull null
      val ownerId = obj["home_owner"]?.jsonPrimitive?.longOrNull
        ?: obj["home_owner"]?.jsonPrimitive?.content?.toLongOrNull()
        ?: return@mapNotNull null
      CloudHomeRef(homeId = homeId, ownerId = ownerId)
    }
  }

  fun parseDeviceList(rawObj: JsonObject, server: String): List<CloudDeviceSummary> {
    val result = rawObj["result"] as? JsonObject ?: return emptyList()
    val devices = result["device_info"] as? JsonArray ?: return emptyList()
    return devices.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val did = obj["did"]?.jsonPrimitive?.content.orEmpty()
      if (did.isBlank()) return@mapNotNull null
      val rawToken = obj["token"]?.jsonPrimitive?.content.orEmpty()
        .trim()
        .replace(":", "")
        .replace("-", "")
        .lowercase()
      CloudDeviceSummary(
        did = did,
        name = obj["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { "Xiaomi Device" },
        model = obj["model"]?.jsonPrimitive?.content.orEmpty(),
        localIp = obj["localip"]?.jsonPrimitive?.content.orEmpty(),
        token = if (rawToken.length == 32 && rawToken.all { it in '0'..'9' || it in 'a'..'f' }) {
          rawToken
        } else {
          ""
        },
        mac = obj["mac"]?.jsonPrimitive?.content.orEmpty(),
        isOnline = obj["isOnline"]?.jsonPrimitive?.booleanOrNull ?: false,
        server = server,
      )
    }
  }

  fun parseCloudResponse(rawText: String): JsonObject {
    val cleaned = rawText.trim()
    val element = runCatching { json.parseToJsonElement(cleaned) }.getOrElse { ex ->
      throw XiaomiCloudApiException(-1, "Malformed Xiaomi Cloud JSON response", ex)
    }
    val obj = element as? JsonObject
      ?: throw XiaomiCloudApiException(-1, "Unexpected Xiaomi Cloud JSON payload")
    val code = obj["code"]?.jsonPrimitive?.intOrNull ?: 0
    val message = obj["message"]?.jsonPrimitive?.content.orEmpty()
    if (isAuthFailure(code, message)) {
      throw XiaomiCloudAuthExpiredException(
        "Xiaomi Cloud authentication expired ($code${if (message.isNotBlank()) ": $message" else ""})"
      )
    }
    if (code != 0) {
      throw XiaomiCloudApiException(
        code = code,
        message = message.ifBlank { "Xiaomi Cloud error ($code)" },
      )
    }
    return obj
  }

  fun extractResultElement(responseObj: JsonObject): JsonElement =
    responseObj["result"]
      ?: throw XiaomiCloudApiException(-1, "Xiaomi Cloud response missing result field")

  private fun isAuthFailure(code: Int, message: String): Boolean {
    if (code == 401 || code == -2 || code == -3 || code == -10002) return true
    val lower = message.lowercase()
    return "auth" in lower || "token" in lower || "expired" in lower || "unauthorized" in lower
  }
}
