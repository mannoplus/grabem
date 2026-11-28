package com.grabem.app.di

import com.grabem.core.common.DefaultDispatcher
import com.grabem.core.common.IoDispatcher
import com.grabem.core.common.PythonDispatcher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DispatchersModule {

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @Singleton
    @PythonDispatcher
    fun providePythonDispatcher(): CoroutineDispatcher {
        val idx = AtomicInteger(1)
        return Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "grabem-py-${idx.getAndIncrement()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
