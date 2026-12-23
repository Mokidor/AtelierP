package com.mokidor.atelierp

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.mokidor.atelierp.data.local.CrashLogStore
import com.mokidor.atelierp.data.network.AtelierHttpClientFactory
import com.mokidor.atelierp.data.sync.ModelSyncWorkerDependencies
import com.mokidor.atelierp.data.worker.GenerationNotificationHelper
import com.mokidor.atelierp.data.worker.GenerationWorkerDependencies
import com.mokidor.atelierp.di.AppContainer
import okio.Path.Companion.toOkioPath
import java.io.File

class AtelierPApp : Application(), SingletonImageLoader.Factory {

    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        CrashLogStore.install(this)
        super.onCreate()
        appContainer = AppContainer(this)
        GenerationWorkerDependencies.init(appContainer)
        ModelSyncWorkerDependencies.init(appContainer)
        GenerationNotificationHelper.ensureChannel(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { AtelierHttpClientFactory.sharedBaseClient },
                    ),
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, COIL_DISK_CACHE_DIR).toOkioPath())
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()

    companion object {
        private const val COIL_DISK_CACHE_DIR = "coil_cache"
        private const val MEMORY_CACHE_PERCENT = 0.25
        private const val DISK_CACHE_MAX_BYTES = 256L * 1024L * 1024L
    }
}
