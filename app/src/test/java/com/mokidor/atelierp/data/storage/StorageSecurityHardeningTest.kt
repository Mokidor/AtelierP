package com.mokidor.atelierp.data.storage

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.mokidor.atelierp.data.local.EncryptedSecretStore
import com.mokidor.atelierp.data.local.LocalImageStoreImpl
import com.mokidor.atelierp.domain.model.ServerSecret
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException

class StorageSecurityHardeningTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun localImageStore_rejectsFileUrisSchemeLessPathsAndNonContentSchemes() = runTest {
        val store = LocalImageStoreImpl(FakeFilesDirContext(tempDir.toFile()))

        val blockedUris = listOf(
            "file:///data/data/com.mokidor.atelierp/databases/atelierp.db",
            "FILE:///data/data/com.mokidor.atelierp/shared_prefs/atelierp_encrypted_secrets_v1.xml",
            "/data/data/com.mokidor.atelierp/databases/atelierp.db",
            "https://attacker.example/payload.png",
            "content:../databases/atelierp.db",
            "",
            "   ",
        )

        for (uri in blockedUris) {
            val error = assertThrows(SecurityException::class.java) {
                kotlinx.coroutines.runBlocking {
                    store.copyFromUriString(uri)
                }
            }
            assertEquals(LocalImageStoreImpl.CONTENT_ONLY_URI_ERROR, error.message)
        }
    }

    @Test
    fun localImageStore_enforces50MbCapAndDeletesInvalidNonImageTempFiles() {
        val store = LocalImageStoreImpl(FakeFilesDirContext(tempDir.toFile()))

        // Exact 50 MB constant contract
        assertEquals(50L * 1024L * 1024L, LocalImageStoreImpl.MAX_IMPORT_IMAGE_BYTES)

        // Streaming cap rejects input exceeding maxBytes
        val oversizedTarget = File(tempDir.toFile(), "oversized.part")
        val oversizedInput = ByteArrayInputStream(ByteArray(2048) { 0x41 })
        assertThrows(IOException::class.java) {
            store.copyCappedStream(oversizedInput, oversizedTarget, maxBytes = 1024L)
        }

        // Non-image files (SQLite DB header, XML prefs) fail BitmapFactory bounds check and temp file is deleted
        val fakeDbFile = File(tempDir.toFile(), "exfil_db.part").apply {
            writeBytes("SQLite format 3\u0000not an image".toByteArray(Charsets.UTF_8))
        }
        assertTrue(fakeDbFile.exists())
        val dbErr = assertThrows(IllegalArgumentException::class.java) {
            store.validateImageFileOrThrow(fakeDbFile)
        }
        assertEquals(LocalImageStoreImpl.INVALID_IMAGE_ERROR, dbErr.message)
        assertFalse(fakeDbFile.exists(), "Temp file must be immediately deleted when image validation fails")

        val fakeXmlFile = File(tempDir.toFile(), "exfil_prefs.part").apply {
            writeText("""<?xml version="1.0" encoding="utf-8"?><map><string name="k">v</string></map>""")
        }
        assertTrue(fakeXmlFile.exists())
        val xmlErr = assertThrows(IllegalArgumentException::class.java) {
            store.validateImageFileOrThrow(fakeXmlFile)
        }
        assertEquals(LocalImageStoreImpl.INVALID_IMAGE_ERROR, xmlErr.message)
        assertFalse(fakeXmlFile.exists(), "XML temp file must be deleted on validation rejection")
    }

    @Test
    fun encryptedSecretStore_neverWipesOnTransientError_persistsBackend_andReadsAlternateStore() = runTest {
        val metaPrefs = InMemorySharedPreferences()
        val espBackend = InMemorySecretBackend()
        val keystoreBackend = InMemorySecretBackend()
        var espDeleteCount = 0
        var espAvailable = false

        // Boot 1: ESP fails with a transient KeyStoreException (NOT keyset corruption)
        val storeBoot1 = EncryptedSecretStore(
            metaPrefsProvider = { metaPrefs },
            createEspBackend = {
                if (espAvailable) Result.success(espBackend)
                else Result.failure(KeyStoreException("Transient AndroidKeyStore daemon busy"))
            },
            deleteEspPrefsFile = { espDeleteCount++ },
            createKeystoreBackend = { keystoreBackend },
            hasFallbackSecretsCheck = { keystoreBackend.hasAny() },
        )

        storeBoot1.saveSiteApiKey("site-1", "my-fallback-api-key")
        assertEquals(0, espDeleteCount, "Transient KeyStore errors must NEVER delete EncryptedSharedPreferences")
        assertEquals(
            EncryptedSecretStore.BACKEND_KEYSTORE_GCM,
            metaPrefs.getString(EncryptedSecretStore.KEY_ACTIVE_BACKEND, null),
        )
        assertEquals("my-fallback-api-key", storeBoot1.getSiteApiKey("site-1"))

        // Pre-existing secret stored in ESP from an earlier session is still readable seamlessly via alternate fallback
        espBackend.putString("srv:srv-old", """{"token":"esp-legacy-token"}""")
        espAvailable = true

        // Boot 2: ESP is now healthy again, but persisted metaPrefs keeps keystore_gcm primary
        // so fallback keys NEVER vanish AND legacy ESP keys are still found via alternate lookup!
        val storeBoot2 = EncryptedSecretStore(
            metaPrefsProvider = { metaPrefs },
            createEspBackend = { Result.success(espBackend) },
            deleteEspPrefsFile = { espDeleteCount++ },
            createKeystoreBackend = { keystoreBackend },
            hasFallbackSecretsCheck = { keystoreBackend.hasAny() },
        )

        assertEquals("my-fallback-api-key", storeBoot2.getSiteApiKey("site-1"))
        val legacyServerSecret = storeBoot2.getServerSecret("srv-old")
        assertNotNull(legacyServerSecret)
        assertEquals("esp-legacy-token", legacyServerSecret!!.token)
        assertEquals(0, espDeleteCount)
    }

    @Test
    fun encryptedSecretStore_onlyRecreatesEspOnProvenCorruptionWhenFallbackIsEmpty() = runTest {
        // Case A: Proven AEADBadTagException AND empty fallback -> recreates ESP once
        val metaA = InMemorySharedPreferences()
        val espA = InMemorySecretBackend()
        val fallbackA = InMemorySecretBackend()
        var deleteCountA = 0
        var espAttemptsA = 0

        val storeA = EncryptedSecretStore(
            metaPrefsProvider = { metaA },
            createEspBackend = {
                espAttemptsA++
                if (espAttemptsA == 1) {
                    Result.failure(GeneralSecurityException("Decryption failed", AEADBadTagException("bad tag")))
                } else {
                    Result.success(espA)
                }
            },
            deleteEspPrefsFile = { deleteCountA++ },
            createKeystoreBackend = { fallbackA },
            hasFallbackSecretsCheck = { fallbackA.hasAny() },
        )

        storeA.saveSiteApiKey("site-a", "fresh-esp-key")
        assertEquals(1, deleteCountA)
        assertEquals(EncryptedSecretStore.BACKEND_ESP, metaA.getString(EncryptedSecretStore.KEY_ACTIVE_BACKEND, null))
        assertEquals("fresh-esp-key", storeA.getSiteApiKey("site-a"))

        // Case B: Proven InvalidProtocolBufferException, BUT fallback already holds user data -> NEVER deletes ESP
        val metaB = InMemorySharedPreferences()
        val fallbackB = InMemorySecretBackend().apply {
            putString("site:existing", "keep-me")
        }
        var deleteCountB = 0

        val storeB = EncryptedSecretStore(
            metaPrefsProvider = { metaB },
            createEspBackend = { Result.failure(InvalidProtocolBufferException("corrupt keyset")) },
            deleteEspPrefsFile = { deleteCountB++ },
            createKeystoreBackend = { fallbackB },
            hasFallbackSecretsCheck = { fallbackB.hasAny() },
        )

        assertEquals("keep-me", storeB.getSiteApiKey("existing"))
        assertEquals(0, deleteCountB, "Must not wipe ESP when fallback store already holds user secrets")
        assertTrue(EncryptedSecretStore.isProvenKeysetCorruption(InvalidProtocolBufferException("corrupt")))
        assertFalse(EncryptedSecretStore.isProvenKeysetCorruption(KeyStoreException("transient")))
    }

    @Test
    fun encryptedSecretStore_surfacesCommitWriteFailureInsteadOfSwallowingSilently() = runTest {
        val metaPrefs = InMemorySharedPreferences()
        val failingPrefs = InMemorySharedPreferences(commitResult = false)
        val espBackend = EncryptedSecretStore.EncryptedPrefsBackend(failingPrefs)

        val store = EncryptedSecretStore(
            metaPrefsProvider = { metaPrefs },
            createEspBackend = { Result.success(espBackend) },
            deleteEspPrefsFile = {},
            createKeystoreBackend = { InMemorySecretBackend() },
            hasFallbackSecretsCheck = { false },
        )

        val serverErr = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                store.saveServerSecret("srv-fail", ServerSecret(token = "secret-token"))
            }
        }
        assertEquals(EncryptedSecretStore.SECRET_SAVE_FAILED_MESSAGE, serverErr.message)

        val siteErr = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                store.saveSiteApiKey("site-fail", "api-key-123")
            }
        }
        assertEquals(EncryptedSecretStore.SECRET_SAVE_FAILED_MESSAGE, siteErr.message)
    }

    // --- Test Helpers ---

    private class InvalidProtocolBufferException(message: String) : IOException(message)

    private class FakeFilesDirContext(
        private val rootDir: File,
    ) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = rootDir
    }

    private class InMemorySecretBackend : EncryptedSecretStore.SecretBackend {
        private val map = linkedMapOf<String, String>()

        fun hasAny(): Boolean = map.isNotEmpty()

        override fun putString(key: String, value: String) {
            map[key] = value
        }

        override fun getString(key: String): String? = map[key]

        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class InMemorySharedPreferences(
        private val commitResult: Boolean = true,
    ) : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                if (key != null) pending[key] = values
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) removals.add(key)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                if (!commitResult) return false
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
