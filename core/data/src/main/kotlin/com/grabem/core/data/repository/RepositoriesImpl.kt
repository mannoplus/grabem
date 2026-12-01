package com.grabem.core.data.repository

import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.dao.VaultDao
import com.grabem.core.data.mapper.toDomain
import com.grabem.core.data.mapper.toEntity
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.DownloadBatch
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.VaultEntry
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.MediaStoreRepository
import com.grabem.core.domain.repository.VaultRepository
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VaultRepositoryImpl @Inject constructor(
    private val vaultDao: VaultDao,
    private val mediaStoreRepository: MediaStoreRepository,
) : VaultRepository {

    override fun observeEntries(
        mediaType: MediaType?,
        query: String,
    ): Flow<List<VaultEntry>> =
        vaultDao.observeActiveEntries(mediaType, query.trim())
            .map { entities -> entities.map { it.toDomain() } }

    override suspend fun upsertEntries(entries: List<VaultEntry>) {
        vaultDao.upsertEntries(entries.map { it.toEntity() })
    }

    override suspend fun setFavorite(entryId: String, isFavorite: Boolean) {
        vaultDao.setFavorite(entryId, isFavorite)
    }

    override suspend fun softDelete(entryId: String) {
        val entry = vaultDao.getById(entryId)
        if (entry != null) {
            mediaStoreRepository.deleteMedia(entry.mediastoreUri)
            vaultDao.softDelete(entryId)
        }
    }

    override suspend fun syncVaultIntegrity(): Int {
        val active = vaultDao.getAllActiveOnce()
        var missingCount = 0
        for (entry in active) {
            val exists = mediaStoreRepository.existsOnDisk(entry.mediastoreUri)
            if (exists == entry.isMissingOnDisk) {
                vaultDao.markMissingOnDisk(entry.entryId, !exists)
            }
            if (!exists) missingCount++
        }
        return missingCount
    }
}

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    private val database: GrabEmDatabase,
    private val batchDao: DownloadBatchDao,
    private val itemDao: DownloadItemDao,
) : DownloadRepository {

    override fun observeBatchesWithItems(): Flow<List<BatchWithItems>> =
        batchDao.observeAllBatchesWithItems().map { rows -> rows.map { it.toDomain() } }

    override suspend fun enqueueBatch(batch: DownloadBatch, items: List<DownloadItem>) {
        database.withTransaction {
            batchDao.upsertBatch(batch.toEntity())
            itemDao.upsertItems(items.map { it.toEntity() })
        }
    }

    override suspend fun deleteBatch(batchId: String) {
        // download_items are removed by the foreign-key cascade on download_batches.
        batchDao.deleteBatch(batchId)
    }
}
