package net.kravos.adblock

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import net.kravos.adblock.data.Http
import net.kravos.adblock.data.Prefs
import net.kravos.adblock.data.Stats
import net.kravos.adblock.vpn.Resolver
import net.kravos.adblock.work.ListWorker

class App : Application(), ImageLoaderFactory {
    lateinit var prefs: Prefs
        private set

    /** Created by the VPN service while it runs. */
    @Volatile var resolver: Resolver? = null

    override fun onCreate() {
        super.onCreate()
        Http.init(this)
        prefs = Prefs(this)
        Stats.load(this)
        ListWorker.schedule(this, prefs.wifiOnlyUpdates.value)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Http.client() }
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(60L * 1024 * 1024).build() }
            .crossfade(120)
            .build()
}
