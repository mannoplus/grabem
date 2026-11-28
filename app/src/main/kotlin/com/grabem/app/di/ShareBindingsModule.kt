package com.grabem.app.di

import com.grabem.app.share.AndroidShareFallbackNotifier
import com.grabem.app.share.ShareFallbackNotifier
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ShareBindingsModule {

    @Binds
    @Singleton
    abstract fun bindShareFallbackNotifier(
        impl: AndroidShareFallbackNotifier,
    ): ShareFallbackNotifier
}
