package com.mokidor.atelierp.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed encrypted credential store implementing [SecretStore].
 *
 * Primary backend uses AndroidX [EncryptedSharedPreferences] + [MasterKey] (Android Keystore
 * AES256-GCM master key, AES256-SIV key encryption, AES256-GCM value encryption).
 *
 * If initialization fails due to corrupted keysets or quirky vendor ROM Keystore/Tink behavior,
 * attempts one clean reset of the encrypted prefs file and, if still unavailable, falls back
 * transparently to direct Android Keystore (`AES/GCM/NoPadding`) encryption over private
 * SharedPreferences. Plaintext secrets are never written to disk or logged.
 */
class EncryptedSecretStore(
    context: Context,
) : SecretStore {

    private val appContext: Context = context.applicationContext
    private val backendLock = Any()

    @Volatile
    private var cachedBackend: SecretBackend? = null

    override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val key = serverKey(cleanId)
            val backend = getOrCreateBackend()
            if (secret.isEmpty) {
                backend.remove(key)
            } else {
                val payload = json.encodeToString(ServerSecret.serializer(), secret)
                backend.putString(key, payload)
            }
        }
    }

    override suspend fun getServerSecret(secretKeyId: String): ServerSecret? {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val raw = getOrCreateBackend().getString(serverKey(cleanId)) ?: return@withContext null
            runCatching {
                json.decodeFromString(ServerSecret.serializer(), raw)
            }.getOrNull()?.takeUnless { it.isEmpty }
        }
    }

    override suspend fun deleteServerSecret(secretKeyId: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            getOrCreateBackend().remove(serverKey(cleanId))
        }
    }

    override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val key = siteKey(cleanId)
            val backend = getOrCreateBackend()
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) {
                backend.remove(key)
            } else {
                backend.putString(key, trimmed)
            }
        }
    }

    override suspend fun getSiteApiKey(secretKeyId: String): String? {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            getOrCreateBackend()
                .getString(siteKey(cleanId))
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    }

    override suspend fun deleteSiteApiKey(secretKeyId: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            getOrCreateBackend().remove(siteKey(cleanId))
        }
    }

    private fun getOrCreateBackend(): SecretBackend {
        cachedBackend?.let { return it }
        return synchronized(backendLock) {
            cachedBackend?.let { return it }
            val created = createEncryptedPrefsBackend()
                ?: recoverEncryptedPrefsBackend()
                ?: createDirectKeystoreBackend()
            cachedBackend = created
            created
        }
    }

    private fun createEncryptedPrefsBackend(): SecretBackend? = runCatching {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val prefs = EncryptedSharedPreferences.create(
            appContext,
            ENCRYPTED_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        EncryptedPrefsBackend(prefs)
    }.onFailure { err ->
        Log.w(TAG, "EncryptedSharedPreferences init failed (${err::class.java.simpleName})")
    }.getOrNull()

    private fun recoverEncryptedPrefsBackend(): SecretBackend? = runCatching {
        appContext.deleteSharedPreferences(ENCRYPTED_PREFS_NAME)
        createEncryptedPrefsBackend()
    }.onFailure { err ->
        Log.w(TAG, "EncryptedSharedPreferences recovery failed (${err::class.java.simpleName})")
    }.getOrNull()

    private fun createDirectKeystoreBackend(): SecretBackend {
        Log.w(TAG, "Falling back to direct AndroidKeyStore AES-GCM secret backend")
        val prefs = appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        return DirectKeystoreAesGcmBackend(prefs, FALLBACK_KEY_ALIAS)
    }

    private interface SecretBackend {
        fun putString(key: String, value: String)
        fun getString(key: String): String?
        fun remove(key: String)
    }

    private class EncryptedPrefsBackend(
        private val prefs: SharedPreferences,
    ) : SecretBackend {
        override fun putString(key: String, value: String) {
            runCatching {
                prefs.edit().putString(key, value).apply()
            }.onFailure { err ->
                Log.w(TAG, "Failed writing encrypted entry (${err::class.java.simpleName})")
            }
        }

        override fun getString(key: String): String? = runCatching {
            prefs.getString(key, null)
        }.onFailure { err ->
            Log.w(TAG, "Failed reading encrypted entry (${err::class.java.simpleName})")
        }.getOrNull()

        override fun remove(key: String) {
            runCatching {
                prefs.edit().remove(key).apply()
            }.onFailure { err ->
                Log.w(TAG, "Failed removing encrypted entry (${err::class.java.simpleName})")
            }
        }
    }

    private class DirectKeystoreAesGcmBackend(
        private val prefs: SharedPreferences,
        private val keyAlias: String,
    ) : SecretBackend {

        private val cryptoLock = Any()

        override fun putString(key: String, value: String) {
            synchronized(cryptoLock) {
                runCatching {
                    val secretKey = getOrCreateSecretKey()
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.ENCRYPT_MODE, secretKey)
                    val iv = cipher.iv
                    val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))

                    val packed = ByteArray(1 + iv.size + ciphertext.size)
                    packed[0] = iv.size.toByte()
                    System.arraycopy(iv, 0, packed, 1, iv.size)
                    System.arraycopy(ciphertext, 0, packed, 1 + iv.size, ciphertext.size)

                    val encoded = Base64.encodeToString(packed, Base64.NO_WRAP)
                    prefs.edit().putString(hashKey(key), encoded).apply()
                }.onFailure { err ->
                    Log.w(TAG, "Keystore AES-GCM encrypt failed (${err::class.java.simpleName})")
                }
            }
        }

        override fun getString(key: String): String? {
            synchronized(cryptoLock) {
                return runCatching {
                    val encoded = prefs.getString(hashKey(key), null) ?: return null
                    val packed = Base64.decode(encoded, Base64.NO_WRAP)
                    if (packed.size < 2) return null
                    val ivLen = packed[0].toInt() and 0xFF
                    if (ivLen <= 0 || packed.size <= 1 + ivLen) return null

                    val iv = packed.copyOfRange(1, 1 + ivLen)
                    val ciphertext = packed.copyOfRange(1 + ivLen, packed.size)
                    val secretKey = getOrCreateSecretKey()
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                    val plaintext = cipher.doFinal(ciphertext)
                    String(plaintext, Charsets.UTF_8)
                }.onFailure { err ->
                    Log.w(TAG, "Keystore AES-GCM decrypt failed (${err::class.java.simpleName})")
                }.getOrNull()
            }
        }

        override fun remove(key: String) {
            synchronized(cryptoLock) {
                runCatching {
                    prefs.edit().remove(hashKey(key)).apply()
                }
            }
        }

        private fun getOrCreateSecretKey(): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }

        private fun hashKey(rawKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray(Charsets.UTF_8))
            return "ks_" + digest.joinToString("") { "%02x".format(it) }
        }
    }

    companion object {
        private const val TAG = "AtelierSecretStore"
        private const val ENCRYPTED_PREFS_NAME = "atelierp_encrypted_secrets_v1"
        private const val FALLBACK_PREFS_NAME = "atelierp_keystore_secrets_v1"
        private const val FALLBACK_KEY_ALIAS = "atelierp_secrets_aes_gcm_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        private fun serverKey(secretKeyId: String): String = "srv:$secretKeyId"
        private fun siteKey(secretKeyId: String): String = "site:$secretKeyId"
    }
}
