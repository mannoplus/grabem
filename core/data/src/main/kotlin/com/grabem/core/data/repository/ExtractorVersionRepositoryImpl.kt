package com.grabem.core.data.repository

import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.dao.ExtractorVersionDao
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.data.mapper.toDomain
import com.grabem.core.domain.model.ExtractorVersion
import com.grabem.core.domain.repository.ExtractorVersionRepository
import com.grabem.core.domain.repository.MediaExtractorGateway
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class ExtractorVersionRepositoryImpl @Inject constructor(
    private val extractorVersionDao: ExtractorVersionDao,
    private val mediaExtractorGateway: MediaExtractorGateway,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ExtractorVersionRepository {

    override fun observeVersions(): Flow<List<ExtractorVersion>> =
        extractorVersionDao.observeAll().map { entities ->
            if (entities.isEmpty()) DEFAULT_BASELINE_VERSIONS else entities.map { it.toDomain() }
        }

    override suspend fun refreshRuntimeVersions(): Result<List<ExtractorVersion>> =
        withContext(ioDispatcher) {
            val now = System.currentTimeMillis()
            val runtimeResult = mediaExtractorGateway.getRuntimeVersions()
            runtimeResult.map { versions ->
                val tracked = listOf("yt-dlp", "gallery-dl", "requests", "python")
                tracked.mapNotNull { pkg ->
                    val detectedVersion = versions[pkg]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val existing = extractorVersionDao.getByPackage(pkg)
                    val entity = ExtractorVersionEntity(
                        packageName = pkg,
                        bundledVersion = existing?.bundledVersion ?: detectedVersion,
                        otaVersion = if (existing?.bundledVersion != null && existing.bundledVersion != detectedVersion) {
                            detectedVersion
                        } else {
                            existing?.otaVersion
                        },
                        sha256Hash = existing?.sha256Hash,
                        installPath = existing?.installPath,
                        lastCheckedAt = now,
                        isActive = true,
                    )
                    extractorVersionDao.upsert(entity)
                    entity.toDomain()
                }
            }
        }

    private companion object {
        val DEFAULT_BASELINE_VERSIONS = listOf(
            ExtractorVersion("yt-dlp", "Bundled (Chaquopy)", null, null, null, null, true),
            ExtractorVersion("gallery-dl", "Bundled (Chaquopy)", null, null, null, null, true),
            ExtractorVersion("requests", "Bundled (Chaquopy)", null, null, null, null, true),
            ExtractorVersion("python", "3.13", null, null, null, null, true),
        )
    }
}
