package com.grabem.core.data.vault

import android.content.Context
import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.dao.PlatformSessionDao
import com.grabem.core.data.db.entity.PlatformSessionEntity
import com.grabem.core.data.mapper.toDomain
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.EphemeralCookieHandle
import com.grabem.core.domain.util.PlatformCookieRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Stores per-platform Netscape `cookies.txt` credentials encrypted via Android Keystore (`EncryptedFile`)
 * and materializes short-lived `0600` temp handles cleaned up immediately after extractor execution.
 */
@Singleton
class EncryptedCookieVaultImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val platformSessionDao: PlatformSessionDao,
    private val cryptoStorage: CookieCryptoStorage,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CookieVaultRepository {

    private val vaultMutex = Mutex()

    private val ephemeralDir: File by lazy {
        File(context.cacheDir, EPHEMERAL_DIR_NAME).apply { mkdirs() }
    }

    override fun observeSessions(): Flow<List<PlatformSession>> =
        platformSessionDao.observeAll().map { entities ->
            val byPlatform = entities.associateBy { it.platform }
            PlatformCookieRegistry.supportedAuthPlatforms.map { platform ->
                byPlatform[platform]?.toDomain() ?: defaultPublicSession(platform)
            }
        }

    override suspend fun getSession(platform: Platform): PlatformSession? = withContext(ioDispatcher) {
        platformSessionDao.getByPlatform(platform)?.toDomain()
    }

    override suspend fun syncWebViewCookies(
        platform: Platform,
        domainCookies: Map<String, String>,
    ): Result<PlatformSession> = withContext(ioDispatcher) {
        runCatching {
            val netscapeContent = NetscapeCookieSerializer.serialize(
                platform = platform,
                domainCookies = domainCookies,
            )
            require(netscapeContent.isNotBlank()) {
                "No valid cookies captured for ${platform.displayName}"
            }
            persistEncryptedCookies(platform, netscapeContent)
        }
    }

    override suspend fun importNetscapeCookies(
        platform: Platform,
        rawNetscapeContent: String,
    ): Result<PlatformSession> = withContext(ioDispatcher) {
        runCatching {
            val normalized = NetscapeCookieSerializer.normalizeImportedNetscape(rawNetscapeContent)
            require(normalized.isNotBlank()) {
                "Imported file did not contain any valid Netscape cookie entries"
            }
            persistEncryptedCookies(platform, normalized)
        }
    }

    override suspend fun openTempCookieFile(platform: Platform): EphemeralCookieHandle =
        withContext(ioDispatcher) {
            vaultMutex.withLock {
                purgeStaleEphemeralFiles()
                val session = platformSessionDao.getByPlatform(platform)
                val filename = session?.encryptedCookieFilename
                    ?: encryptedFilenameFor(platform)
                if (!cryptoStorage.exists(filename)) {
                    return@withLock NoOpCookieHandle
                }

                val decrypted = runCatching { cryptoStorage.readDecrypted(filename) }.getOrNull()
                if (decrypted.isNullOrBlank()) {
                    // Mark corrupted or empty vault blob as expired so caller prompts re-auth instead of crashing.
                    cryptoStorage.deleteEncrypted(filename)
                    platformSessionDao.upsertSession(
                        PlatformSessionEntity(
                            platform = platform,
                            domain = session?.domain ?: primaryDomainFor(platform),
                            isAuthenticated = false,
                            lastSyncedAt = session?.lastSyncedAt,
                            encryptedCookieFilename = null,
                            cookieStatus = CookieStatus.EXPIRED,
                        ),
                    )
                    return@withLock NoOpCookieHandle
                }

                ephemeralDir.mkdirs()
                val tempFile = File(
                    ephemeralDir,
                    "${platform.name.lowercase(Locale.US)}_${UUID.randomUUID()}.cookies.txt",
                )
                tempFile.writeText(decrypted, StandardCharsets.UTF_8)
                applyOwnerOnlyPermissions(tempFile)
                ScopedFileCookieHandle(tempFile)
            }
        }

    override suspend fun <T> withDecryptedCookieFile(
        platform: Platform,
        block: suspend (cookieFilePath: String?) -> T,
    ): T {
        val handle = openTempCookieFile(platform)
        return handle.use { active ->
            block(active.filePath)
        }
    }

    override suspend fun clearSession(platform: Platform): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            vaultMutex.withLock {
                val existing = platformSessionDao.getByPlatform(platform)
                val filename = existing?.encryptedCookieFilename ?: encryptedFilenameFor(platform)
                cryptoStorage.deleteEncrypted(filename)
                platformSessionDao.upsertSession(
                    PlatformSessionEntity(
                        platform = platform,
                        domain = existing?.domain ?: primaryDomainFor(platform),
                        isAuthenticated = false,
                        lastSyncedAt = null,
                        encryptedCookieFilename = null,
                        cookieStatus = CookieStatus.PUBLIC_ONLY,
                    ),
                )
            }
        }
    }

    private suspend fun persistEncryptedCookies(
        platform: Platform,
        netscapeContent: String,
    ): PlatformSession = vaultMutex.withLock {
        val filename = encryptedFilenameFor(platform)
        cryptoStorage.writeEncrypted(filename, netscapeContent)

        val cookieNames = NetscapeCookieSerializer.extractCookieNames(netscapeContent)
        val hasAuth = PlatformCookieRegistry.hasAuthToken(platform, cookieNames)
        val now = System.currentTimeMillis()
        val entity = PlatformSessionEntity(
            platform = platform,
            domain = primaryDomainFor(platform),
            isAuthenticated = hasAuth,
            lastSyncedAt = now,
            encryptedCookieFilename = filename,
            cookieStatus = if (hasAuth) CookieStatus.ACTIVE else CookieStatus.PUBLIC_ONLY,
        )
        platformSessionDao.upsertSession(entity)
        entity.toDomain()
    }

    private fun purgeStaleEphemeralFiles() {
        val cutoffMs = System.currentTimeMillis() - STALE_TEMP_TTL_MS
        ephemeralDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoffMs) {
                wipeAndDelete(file)
            }
        }
    }

    private fun defaultPublicSession(platform: Platform): PlatformSession = PlatformSession(
        platform = platform,
        domain = primaryDomainFor(platform),
        isAuthenticated = false,
        lastSyncedAt = null,
        encryptedCookieFilename = null,
        cookieStatus = CookieStatus.PUBLIC_ONLY,
    )

    private fun primaryDomainFor(platform: Platform): String =
        PlatformCookieRegistry.specFor(platform)?.primaryDomain
            ?: ".${platform.name.lowercase(Locale.US)}.com"

    private fun encryptedFilenameFor(platform: Platform): String =
        "${platform.name.lowercase(Locale.US)}.cookies.enc"

    private object NoOpCookieHandle : EphemeralCookieHandle {
        override val filePath: String? = null
        override fun close() = Unit
    }

    private class ScopedFileCookieHandle(
        private val file: File,
    ) : EphemeralCookieHandle {
        @Volatile
        private var closed = false

        override val filePath: String?
            get() = if (closed) null else file.absolutePath

        override fun close() {
            if (!closed) {
                closed = true
                wipeAndDelete(file)
            }
        }
    }

    private companion object {
        const val EPHEMERAL_DIR_NAME = "ephemeral_cookies"
        const val STALE_TEMP_TTL_MS = 60L * 60L * 1000L

        fun applyOwnerOnlyPermissions(file: File) {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
            file.setExecutable(false, false)
        }

        fun wipeAndDelete(file: File) {
            runCatching {
                if (file.exists()) {
                    val length = file.length().coerceIn(0L, 1024L * 1024L).toInt()
                    if (length > 0) {
                        file.writeBytes(ByteArray(length))
                    }
                    file.delete()
                }
            }
        }
    }
}
