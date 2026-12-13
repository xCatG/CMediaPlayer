package com.cattailsw.mediaplayer

import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File

object DIGraph {
    lateinit var okHttpClient: OkHttpClient
        private set

    fun provide(context: Context) {
        okHttpClient = OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, "http_cache"), 20L * 1024 * 1024))
            .build()
    }
}
