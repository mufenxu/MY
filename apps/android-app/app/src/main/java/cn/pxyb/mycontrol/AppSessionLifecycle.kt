package cn.pxyb.mycontrol

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.StrictMode
import cn.pxyb.mycontrol.core.network.HttpClientProvider
import cn.pxyb.mycontrol.data.SessionStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import java.io.File

class MyControlApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build(),
            )
        }
        container = AppContainer(this)
        HttpClientProvider.configureDiskCache(cacheDir)
        // 放在最前面：越早安装，越能覆盖启动阶段的崩溃。
        cn.pxyb.mycontrol.data.CrashReporter.install(this)
        cn.pxyb.mycontrol.data.RuntimeSecurity.initialize(this)
        AppSessionLifecycle.initialize(this, container.sessionStore)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { HttpClientProvider.client }))
                add(SvgDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
}

internal object AppSessionLifecycle : Application.ActivityLifecycleCallbacks {
    private lateinit var sessionStore: SessionStore
    private var startedActivities = 0
    private var authenticationRequests = 0
    @Volatile var isForeground = false
        private set

    fun initialize(application: Application, store: SessionStore) {
        sessionStore = store
        application.registerActivityLifecycleCallbacks(this)
    }

    fun beginAuthentication() { authenticationRequests += 1 }

    fun endAuthentication() {
        authenticationRequests = (authenticationRequests - 1).coerceAtLeast(0)
        lockWhenBackground()
    }

    private fun lockWhenBackground() {
        if (!isForeground && authenticationRequests == 0 && sessionStore.isLockEnabled()) sessionStore.lock()
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities += 1
        isForeground = true
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0 && !activity.isChangingConfigurations) {
            isForeground = false
            lockWhenBackground()
        }
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
