package net.kravos.adblock.data

import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

object Http {
    const val TAG = "Stit"
    private lateinit var c: OkHttpClient

    fun init(ctx: Context) {
        c = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .cache(Cache(File(ctx.cacheDir, "http"), 8L * 1024 * 1024))
            .build()
    }

    fun client(): OkHttpClient = c
}
