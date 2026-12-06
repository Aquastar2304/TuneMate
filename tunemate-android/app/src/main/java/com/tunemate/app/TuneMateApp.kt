package com.tunemate.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.notifications.Channels
import com.tunemate.app.ui.theme.Manrope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

/** Application: builds the container, notification channels, the Coil loader and lifecycle hooks. */
class TuneMateApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Channels.create(this)
        Manrope.init(this)
        container.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(ForegroundObserver())
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.okHttp })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()

    /** Foreground: mark app use, refresh the bell. Background: flush listening events. */
    private inner class ForegroundObserver : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            container.appScope.launch(Dispatchers.IO) { container.settings.markAppOpened() }
            if (container.session.state.value is SessionState.SignedIn) container.notifications.startPolling()
        }

        override fun onStop(owner: LifecycleOwner) {
            container.notifications.stopPolling()
            val userId = container.session.userId ?: return
            container.appScope.launch(Dispatchers.IO) { container.listenQueue.flush(userId) }
        }
    }
}
