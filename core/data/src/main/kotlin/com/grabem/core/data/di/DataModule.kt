package com.grabem.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.work.WorkManager
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.data.db.dao.AdBlockDao
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.dao.ExtractorVersionDao
import com.grabem.core.data.db.dao.PlatformSessionDao
import com.grabem.core.data.db.dao.VaultDao
import com.grabem.core.data.download.BatchDownloadOrchestratorImpl
import com.grabem.core.data.download.BinaryStreamDownloader
import com.grabem.core.data.download.OkHttpStreamDownloader
import com.grabem.core.data.ota.OtaUpdateManagerImpl
import com.grabem.core.data.prefs.UserPreferencesRepositoryImpl
import com.grabem.core.data.update.AppUpdateRepositoryImpl
import com.grabem.core.data.repository.AdBlockRepositoryImpl
import com.grabem.core.data.repository.DownloadRepositoryImpl
import com.grabem.core.data.repository.ExtractorVersionRepositoryImpl
import com.grabem.core.data.repository.MediaExtractorGatewayImpl
import com.grabem.core.data.repository.VaultRepositoryImpl
import com.grabem.core.data.vault.CookieCryptoStorage
import com.grabem.core.data.vault.EncryptedCookieVaultImpl
import com.grabem.core.data.vault.JetpackEncryptedCookieStorage
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.ExtractorVersionRepository
import com.grabem.core.domain.repository.MediaExtractorGateway
import com.grabem.core.domain.repository.OtaUpdateManager
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.repository.VaultRepository
import com.grabem.core.domain.update.AppUpdateRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

private val Context.grabemPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "grabem_user_prefs",
)

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideGrabEmDatabase(
        @ApplicationContext context: Context,
    ): GrabEmDatabase = Room.databaseBuilder(
        context,
        GrabEmDatabase::class.java,
        GrabEmDatabase.DATABASE_NAME,
    )
        .addMigrations(
            GrabEmDatabase.MIGRATION_1_2,
            GrabEmDatabase.MIGRATION_2_3,
            GrabEmDatabase.MIGRATION_3_4,
        )
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .build()

    @Provides fun provideDownloadBatchDao(db: GrabEmDatabase): DownloadBatchDao = db.downloadBatchDao()
    @Provides fun provideDownloadItemDao(db: GrabEmDatabase): DownloadItemDao = db.downloadItemDao()
    @Provides fun provideVaultDao(db: GrabEmDatabase): VaultDao = db.vaultDao()
    @Provides fun providePlatformSessionDao(db: GrabEmDatabase): PlatformSessionDao = db.platformSessionDao()
    @Provides fun provideExtractorVersionDao(db: GrabEmDatabase): ExtractorVersionDao = db.extractorVersionDao()
    @Provides fun provideAdBlockDao(db: GrabEmDatabase): AdBlockDao = db.adBlockDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.grabemPreferencesDataStore

    @Provides
    @Singleton
    fun provideWorkManager(
        @ApplicationContext context: Context,
    ): WorkManager = WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindingsModule {
    @Binds
    @Singleton
    abstract fun bindUserPreferencesRepository(
        impl: UserPreferencesRepositoryImpl,
    ): UserPreferencesRepository

    @Binds
    @Singleton
    abstract fun bindVaultRepository(
        impl: VaultRepositoryImpl,
    ): VaultRepository

    @Binds
    @Singleton
    abstract fun bindDownloadRepository(
        impl: DownloadRepositoryImpl,
    ): DownloadRepository

    @Binds
    @Singleton
    abstract fun bindCookieCryptoStorage(
        impl: JetpackEncryptedCookieStorage,
    ): CookieCryptoStorage

    @Binds
    @Singleton
    abstract fun bindCookieVaultRepository(
        impl: EncryptedCookieVaultImpl,
    ): CookieVaultRepository

    @Binds
    @Singleton
    abstract fun bindBinaryStreamDownloader(
        impl: OkHttpStreamDownloader,
    ): BinaryStreamDownloader

    @Binds
    @Singleton
    abstract fun bindBatchDownloadOrchestrator(
        impl: BatchDownloadOrchestratorImpl,
    ): BatchDownloadOrchestrator

    @Binds
    @Singleton
    abstract fun bindMediaExtractorGateway(
        impl: MediaExtractorGatewayImpl,
    ): MediaExtractorGateway

    @Binds
    @Singleton
    abstract fun bindExtractorVersionRepository(
        impl: ExtractorVersionRepositoryImpl,
    ): ExtractorVersionRepository

    @Binds
    @Singleton
    abstract fun bindOtaUpdateManager(
        impl: OtaUpdateManagerImpl,
    ): OtaUpdateManager

    @Binds
    @Singleton
    abstract fun bindAdBlockRepository(
        impl: AdBlockRepositoryImpl,
    ): AdBlockRepository

    @Binds
    @Singleton
    abstract fun bindAppUpdateRepository(
        impl: AppUpdateRepositoryImpl,
    ): AppUpdateRepository
}
