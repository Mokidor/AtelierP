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
import javax.crypto.AEADBadTagException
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
 * Durability and failure-handling invariants:
 * - Never wipes stored encrypted preferences on transient Keystore or generic initialization errors.
 * - Only recreates an unusable `EncryptedSharedPreferences` file on proven keyset corruption
 *   ([AEADBadTagException] or `InvalidProtocolBufferException`) AND only when the fallback store
 *   holds no saved secrets.
 * - Persists the active backend (`"esp"` vs `"keystore_gcm"`) in a tiny non-secret metadata prefs
 *   file (`atelierp_secret_store_meta`) so fallback secrets never disappear if ESP recovers later.
 * - Reads check the alternate backend seamlessly when the primary store has no entry for a key.
 * - Write failures propagate [IllegalStateException] instead of silently reporting success.
 * - Plaintext secrets are never written to disk or logged.
 */
class EncryptedSecretStore internal constructor(
    private val metaPrefsProvider: () -> SharedPreferences,
    private val createEspBackend: () -> Result<SecretBackend>,
    private val deleteEspPrefsFile: () -> Unit,
    private val createKeystoreBackend: () -> SecretBackend,
    private val hasFallbackSecretsCheck: () -> Boolean,
) : SecretStore {

    constructor(context: Context) : this(
        metaPrefsProvider = {
            context.applicationContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
        },
        createEspBackend = { createDefaultEncryptedPrefsBackend(context.applicationContext) },
        deleteEspPrefsFile = { deleteDefaultEncryptedPrefs(context.applicationContext) },
        createKeystoreBackend = { createDefaultDirectKeystoreBackend(context.applicationContext) },
        hasFallbackSecretsCheck = { checkFallbackHasSecrets(context.applicationContext) },
    )

    private val backendLock = Any()

    @Volatile
    private var cachedPrimary: Pair<String, SecretBackend>? = null

    @Volatile
    private var cachedAlternate: SecretBackend? = null

    @Volatile
    private var alternateLookupAttempted: Boolean = false

    override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val key = serverKey(cleanId)
            val (_, primary) = getOrCreatePrimaryBackend()
            if (secret.isEmpty) {
                removeFromAllBackends(key, primary)
            } else {
                val payload = json.encodeToString(ServerSecret.serializer(), secret)
                primary.putString(key, payload)
                removeFromAlternateSilently(key)
            }
        }
    }

    override suspend fun getServerSecret(secretKeyId: String): ServerSecret? {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val raw = readWithAlternateFallback(serverKey(cleanId)) ?: return@withContext null
            runCatching {
                json.decodeFromString(ServerSecret.serializer(), raw)
            }.getOrNull()?.takeUnless { it.isEmpty }
        }
    }

    override suspend fun deleteServerSecret(secretKeyId: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val (_, primary) = getOrCreatePrimaryBackend()
            removeFromAllBackends(serverKey(cleanId), primary)
        }
    }

    override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val key = siteKey(cleanId)
            val (_, primary) = getOrCreatePrimaryBackend()
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) {
                removeFromAllBackends(key, primary)
            } else {
                primary.putString(key, trimmed)
                removeFromAlternateSilently(key)
            }
        }
    }

    override suspend fun getSiteApiKey(secretKeyId: String): String? {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            readWithAlternateFallback(siteKey(cleanId))
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    }

    override suspend fun deleteSiteApiKey(secretKeyId: String) {
        val cleanId = secretKeyId.trim()
        if (cleanId.isEmpty()) return
        withContext(Dispatchers.IO) {
            val (_, primary) = getOrCreatePrimaryBackend()
            removeFromAllBackends(siteKey(cleanId), primary)
        }
    }

    private fun readWithAlternateFallback(key: String): String? {
        val (primaryId, primary) = getOrCreatePrimaryBackend()
        val primaryValue = primary.getString(key)
        if (!primaryValue.isNullOrEmpty()) return primaryValue

        val alternate = getOrCreateAlternateBackend(primaryId) ?: return null
        return alternate.getString(key)
    }

    private fun removeFromAllBackends(key: String, primary: SecretBackend) {
        primary.remove(key)
        removeFromAlternateSilently(key)
    }

    private fun removeFromAlternateSilently(key: String) {
        val primaryId = cachedPrimary?.first ?: return
        runCatching {
            getOrCreateAlternateBackend(primaryId)?.remove(key)
        }
    }

    private fun getOrCreatePrimaryBackend(): Pair<String, SecretBackend> {
        cachedPrimary?.let { return it }
        return synchronized(backendLock) {
            cachedPrimary?.let { return it }

            val persistedBackend = readPersistedBackend()
            val resolved: Pair<String, SecretBackend> = when (persistedBackend) {
                BACKEND_KEYSTORE_GCM -> {
                    BACKEND_KEYSTORE_GCM to createKeystoreBackend()
                }
                else -> {
                    resolveEspOrFallback()
                }
            }

            cachedPrimary = resolved
            persistBackend(resolved.first)
            resolved
        }
    }

    private fun resolveEspOrFallback(): Pair<String, SecretBackend> {
        val initialAttempt = createEspBackend()
        initialAttempt.getOrNull()?.let { esp ->
            return BACKEND_ESP to esp
        }

        val failure = initialAttempt.exceptionOrNull()
        val fallbackHasData = runCatching { hasFallbackSecretsCheck() }.getOrDefault(false)

        if (failure != null && isProvenKeysetCorruption(failure) && !fallbackHasData) {
            Log.w(
                TAG,
                "Recreating corrupted EncryptedSharedPreferences (${failure::class.java.simpleName})",
            )
            deleteEspPrefsFile()
            createEspBackend().getOrNull()?.let { recovered ->
                return BACKEND_ESP to recovered
            }
        } else if (failure != null) {
            Log.w(
                TAG,
                "Preserving existing EncryptedSharedPreferences on non-corruption/non-empty fallback (${failure::class.java.simpleName})",
            )
        }

        Log.w(TAG, "Falling back to direct AndroidKeyStore AES-GCM secret backend")
        return BACKEND_KEYSTORE_GCM to createKeystoreBackend()
    }

    private fun getOrCreateAlternateBackend(primaryId: String): SecretBackend? {
        cachedAlternate?.let { return it }
        if (alternateLookupAttempted) return null
        return synchronized(backendLock) {
            cachedAlternate?.let { return it }
            if (alternateLookupAttempted) return null
            alternateLookupAttempted = true

            val alternate = when (primaryId) {
                BACKEND_ESP -> {
                    if (runCatching { hasFallbackSecretsCheck() }.getOrDefault(false)) {
                        runCatching { createKeystoreBackend() }.getOrNull()
                    } else {
                        null
                    }
                }
                BACKEND_KEYSTORE_GCM -> {
                    // Never delete ESP during alternate read lookup; only open if currently usable.
                    createEspBackend().getOrNull()
                }
                else -> null
            }
            cachedAlternate = alternate
            alternate
        }
    }

    private fun readPersistedBackend(): String? = runCatching {
        metaPrefsProvider().getString(KEY_ACTIVE_BACKEND, null)?.trim()
    }.getOrNull()

    private fun persistBackend(backendId: String) {
        runCatching {
            metaPrefsProvider().edit().putString(KEY_ACTIVE_BACKEND, backendId).commit()
        }
    }

    internal interface SecretBackend {
        fun putString(key: String, value: String)
        fun getString(key: String): String?
        fun remove(key: String)
    }

    internal class EncryptedPrefsBackend(
        private val prefs: SharedPreferences,
    ) : SecretBackend {
        override fun putString(key: String, value: String) {
            val committed = try {
                prefs.edit().putString(key, value).commit()
            } catch (err: Throwable) {
                Log.w(TAG, "Failed writing encrypted entry (${err::class.java.simpleName})")
                throw IllegalStateException(SECRET_SAVE_FAILED_MESSAGE, err)
            }
            if (!committed) {
                Log.w(TAG, "EncryptedSharedPreferences commit returned false")
                throw IllegalStateException(SECRET_SAVE_FAILED_MESSAGE)
            }
        }

        override fun getString(key: String): String? = runCatching {
            prefs.getString(key, null)
        }.onFailure { err ->
            Log.w(TAG, "Failed reading encrypted entry (${err::class.java.simpleName})")
        }.getOrNull()

        override fun remove(key: String) {
            runCatching {
                prefs.edit().remove(key).commit()
            }.onFailure { err ->
                Log.w(TAG, "Failed removing encrypted entry (${err::class.java.simpleName})")
            }
        }
    }

    internal class DirectKeystoreAesGcmBackend(
        private val prefs: SharedPreferences,
        private val keyAlias: String,
    ) : SecretBackend {

        private val cryptoLock = Any()

        override fun putString(key: String, value: String) {
            synchronized(cryptoLock) {
                val committed = try {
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
                    prefs.edit().putString(hashKey(key), encoded).commit()
                } catch (err: Throwable) {
                    Log.w(TAG, "Keystore AES-GCM encrypt failed (${err::class.java.simpleName})")
                    throw IllegalStateException(SECRET_SAVE_FAILED_MESSAGE, err)
                }
                if (!committed) {
                    Log.w(TAG, "Keystore AES-GCM SharedPreferences commit returned false")
                    throw IllegalStateException(SECRET_SAVE_FAILED_MESSAGE)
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
                    prefs.edit().remove(hashKey(key)).commit()
                }.onFailure { err ->
                    Log.w(TAG, "Keystore AES-GCM remove failed (${err::class.java.simpleName})")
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
            return FALLBACK_KEY_PREFIX + digest.joinToString("") { "%02x".format(it) }
        }
    }

    companion object {
        private const val TAG = "AtelierSecretStore"
        private const val ENCRYPTED_PREFS_NAME = "atelierp_encrypted_secrets_v1"
        private const val FALLBACK_PREFS_NAME = "atelierp_keystore_secrets_v1"
        internal const val META_PREFS_NAME = "atelierp_secret_store_meta"
        internal const val KEY_ACTIVE_BACKEND = "active_backend"
        internal const val BACKEND_ESP = "esp"
        internal const val BACKEND_KEYSTORE_GCM = "keystore_gcm"
        internal const val SECRET_SAVE_FAILED_MESSAGE = "密钥加密保存失败，请重试"
        private const val FALLBACK_KEY_PREFIX = "ks_"
        private const val FALLBACK_KEY_ALIAS = "atelierp_secrets_aes_gcm_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val MAX_CAUSE_DEPTH = 12

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        private fun serverKey(secretKeyId: String): String = "srv:$secretKeyId"
        private fun siteKey(secretKeyId: String): String = "site:$secretKeyId"

        internal fun isProvenKeysetCorruption(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                if (current is AEADBadTagException) return true
                val simpleName = current::class.java.simpleName
                val fqName = current::class.java.name
                if (simpleName == "InvalidProtocolBufferException" ||
                    fqName.endsWith(".InvalidProtocolBufferException")
                ) {
                    return true
                }
                val next = current.cause
                if (next === current) break
                current = next
                depth++
            }
            return false
        }

        private fun createDefaultEncryptedPrefsBackend(appContext: Context): Result<SecretBackend> = runCatching {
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
        }

        private fun deleteDefaultEncryptedPrefs(appContext: Context) {
            runCatching {
                appContext.deleteSharedPreferences(ENCRYPTED_PREFS_NAME)
            }
        }

        private fun createDefaultDirectKeystoreBackend(appContext: Context): SecretBackend {
            val prefs = appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
            return DirectKeystoreAesGcmBackend(prefs, FALLBACK_KEY_ALIAS)
        }

        private fun checkFallbackHasSecrets(appContext: Context): Boolean = runCatching {
            val prefs = appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
            prefs.all.keys.any { it.startsWith(FALLBACK_KEY_PREFIX) }
        }.getOrDefault(false)
    }
}
