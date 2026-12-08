package com.sahil.mipurifier.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class XiaomiCloudSession(
  val userId: String,
  val cUserId: String = "",
  val passToken: String,
  val ssecurity: String,
  val serviceToken: String,
  val deviceId: String,
  val country: String = "",
  val savedAtEpochMs: Long = 0L,
  val needsReauth: Boolean = false,
) {
  val isUsable: Boolean
    get() = !needsReauth &&
      userId.isNotBlank() &&
      ssecurity.isNotBlank() &&
      serviceToken.isNotBlank() &&
      deviceId.isNotBlank()
}

interface CloudSessionStore {
  fun load(): XiaomiCloudSession?
  fun save(session: XiaomiCloudSession)
  fun clear()
}

/**
 * Stores Xiaomi Cloud session credentials (passToken, ssecurity, serviceToken, userId, deviceId)
 * encrypted at rest via an Android Keystore AES-256-GCM key.
 */
class EncryptedCloudSessionStore(context: Context) : CloudSessionStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val lock = Any()

  override fun load(): XiaomiCloudSession? = synchronized(lock) {
    val encoded = prefs.getString(KEY_SESSION_BLOB, null) ?: return null
    return try {
      val combined = Base64.getDecoder().decode(encoded)
      if (combined.size <= GCM_IV_LENGTH_BYTES) {
        clearLocked()
        return null
      }
      val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
      val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
      val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
        init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
      }
      val jsonText = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
      json.decodeFromString(XiaomiCloudSession.serializer(), jsonText)
    } catch (_: Exception) {
      clearLocked()
      null
    }
  }

  override fun save(session: XiaomiCloudSession) = synchronized(lock) {
    val payload = json.encodeToString(XiaomiCloudSession.serializer(), session).toByteArray(Charsets.UTF_8)
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
      init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    }
    val iv = cipher.iv
    val ciphertext = cipher.doFinal(payload)
    val combined = ByteArray(iv.size + ciphertext.size)
    System.arraycopy(iv, 0, combined, 0, iv.size)
    System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
    prefs.edit {
      putString(KEY_SESSION_BLOB, Base64.getEncoder().encodeToString(combined))
    }
  }

  override fun clear() = synchronized(lock) {
    clearLocked()
  }

  private fun clearLocked() {
    prefs.edit { remove(KEY_SESSION_BLOB) }
  }

  private fun getOrCreateSecretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    if (existing != null) return existing

    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  private companion object {
    val json = Json { ignoreUnknownKeys = true }
    const val PREFS_NAME = "mi_purifier_cloud_secrets"
    const val KEY_SESSION_BLOB = "encrypted_cloud_session"
    const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val KEY_ALIAS = "mi_purifier_cloud_session_key"
    const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_IV_LENGTH_BYTES = 12
    const val GCM_TAG_LENGTH_BITS = 128
  }
}
