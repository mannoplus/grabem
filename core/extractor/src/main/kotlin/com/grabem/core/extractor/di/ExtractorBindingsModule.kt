package com.grabem.core.extractor.di

import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.PythonExtractorBridge
import com.grabem.core.extractor.cobalt.CobaltFallbackClient
import com.grabem.core.extractor.cobalt.CobaltFallbackClientImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ExtractorBindingsModule {
    @Binds
    @Singleton
    abstract fun bindExtractorBridge(impl: PythonExtractorBridge): ExtractorBridge

    @Binds
    @Singleton
    abstract fun bindCobaltFallbackClient(impl: CobaltFallbackClientImpl): CobaltFallbackClient
}
