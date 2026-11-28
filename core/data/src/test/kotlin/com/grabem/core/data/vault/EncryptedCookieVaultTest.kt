package com.grabem.core.data.vault

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.Platform
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class EncryptedCookieVaultTest {

    private lateinit var context: Context
    private lateinit var database: GrabEmDatabase
    private lateinit var cryptoStorage: ObfuscatingFileCryptoStorage
    private lateinit var vault: EncryptedCookieVaultImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, GrabEmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val vaultDir = File(context.filesDir, "test_cookie_vault_${System.nanoTime()}")
        cryptoStorage = ObfuscatingFileCryptoStorage(vaultDir)
        vault = EncryptedCookieVaultImpl(
            context = context,
            platformSessionDao = database.platformSessionDao(),
            cryptoStorage = cryptoStorage,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        cryptoStorage.rootDir.deleteRecursively()
        File(context.cacheDir, "ephemeral_cookies").deleteRecursively()
    }

    @Test
    fun `syncWebViewCookies encrypts at rest, updates Room ACTIVE, and wipes ephemeral temp file`() = runTest {
        val syncResult = vault.syncWebViewCookies(
            platform = Platform.INSTAGRAM,
            domainCookies = mapOf("https://www.instagram.com/" to "sessionid=secret_ig_token; csrftoken=csrf1"),
        )
        assertTrue(syncResult.isSuccess)
        val session = syncResult.getOrThrow()
        assertTrue(session.isAuthenticated)
        assertEquals(CookieStatus.ACTIVE, session.cookieStatus)
        assertEquals(".instagram.com", session.domain)
        assertEquals("instagram.cookies.enc", session.encryptedCookieFilename)

        val storedFile = File(cryptoStorage.rootDir, "instagram.cookies.enc")
        assertTrue(storedFile.exists())
        val rawStored = storedFile.readText(StandardCharsets.UTF_8)
        assertFalse("Ciphertext at rest must not expose plaintext token", rawStored.contains("secret_ig_token"))

        var observedTempPath: String? = null
        vault.withDecryptedCookieFile(Platform.INSTAGRAM) { tempPath ->
            observedTempPath = tempPath
            assertNotNull(tempPath)
            val tempFile = File(tempPath!!)
            assertTrue(tempFile.exists())
            val decrypted = tempFile.readText(StandardCharsets.UTF_8)
            assertTrue(decrypted.contains(".instagram.com"))
            assertTrue(decrypted.contains("sessionid\tsecret_ig_token"))
        }

        // Ephemeral temp file must be deleted immediately on scope exit
        assertFalse(File(observedTempPath!!).exists())
    }

    @Test
    fun `public cookies mark PUBLIC_ONLY and clearSession deletes vault file and resets Room`() = runTest {
        val publicResult = vault.syncWebViewCookies(
            platform = Platform.X,
            domainCookies = mapOf("https://x.com/" to "guest_id=anon123"),
        )
        assertTrue(publicResult.isSuccess)
        assertFalse(publicResult.getOrThrow().isAuthenticated)
        assertEquals(CookieStatus.PUBLIC_ONLY, publicResult.getOrThrow().cookieStatus)

        vault.clearSession(Platform.X)
        assertFalse(cryptoStorage.exists("x.cookies.enc"))

        val stored = vault.getSession(Platform.X)
        assertNotNull(stored)
        assertFalse(stored!!.isAuthenticated)
        assertEquals(CookieStatus.PUBLIC_ONLY, stored.cookieStatus)
        assertNull(stored.encryptedCookieFilename)

        val observed = vault.observeSessions().first().first { it.platform == Platform.X }
        assertEquals(CookieStatus.PUBLIC_ONLY, observed.cookieStatus)
    }

    /**
     * Test double storing obfuscated ciphertext on disk without requiring hardware AndroidKeyStore in Robolectric.
     */
    private class ObfuscatingFileCryptoStorage(
        val rootDir: File,
    ) : CookieCryptoStorage {
        override fun writeEncrypted(filename: String, plaintext: String) {
            rootDir.mkdirs()
            val encoded = Base64.getEncoder().encodeToString(plaintext.toByteArray(StandardCharsets.UTF_8))
            File(rootDir, filename).writeText("ENC:$encoded", StandardCharsets.UTF_8)
        }

        override fun readDecrypted(filename: String): String? {
            val file = File(rootDir, filename)
            if (!file.exists()) return null
            val raw = file.readText(StandardCharsets.UTF_8).removePrefix("ENC:")
            return String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8)
        }

        override fun deleteEncrypted(filename: String) {
            File(rootDir, filename).delete()
        }

        override fun exists(filename: String): Boolean = File(rootDir, filename).exists()
    }
}
