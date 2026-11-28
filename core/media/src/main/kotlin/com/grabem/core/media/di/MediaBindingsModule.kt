package com.grabem.core.media.di

import com.grabem.core.domain.media.MediaPostProcessor
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.repository.MediaStoreRepository
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.core.media.postprocess.FfmpegBinaryRunner
import com.grabem.core.media.postprocess.Media3MuxDelegate
import com.grabem.core.media.postprocess.Media3MuxDelegateImpl
import com.grabem.core.media.postprocess.MediaPostProcessorImpl
import com.grabem.core.media.postprocess.ProcessFfmpegBinaryRunner
import com.grabem.core.media.storage.MediaStoreRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MediaBindingsModule {
    @Binds
    @Singleton
    abstract fun bindMediaStoreRepository(
        impl: MediaStoreRepositoryImpl,
    ): MediaStoreRepository

    @Binds
    @Singleton
    abstract fun bindMedia3MuxDelegate(
        impl: Media3MuxDelegateImpl,
    ): Media3MuxDelegate

    @Binds
    @Singleton
    abstract fun bindFfmpegBinaryRunner(
        impl: ProcessFfmpegBinaryRunner,
    ): FfmpegBinaryRunner

    @Binds
    @Singleton
    abstract fun bindMediaPostProcessor(
        impl: MediaPostProcessorImpl,
    ): MediaPostProcessor

    @Binds
    @Singleton
    abstract fun bindFloatingPlayerLauncher(
        impl: GrabPlayerController,
    ): FloatingPlayerLauncher
}
