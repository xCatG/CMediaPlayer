package com.cattailsw.mediaplayer

import android.app.Application
import com.google.android.gms.cast.tv.CastReceiverContext

class CMediaPlayerApplication: Application() {
    internal var receiver: CastReceiverContext? = null
        private set

    override fun onCreate() {
        super.onCreate()
        DIGraph.provide(this)
        if (tvDevice && castConnectEnabled) receiver = runCatching {
            CastReceiverContext.initInstance(this)
            CastReceiverContext.getInstance()
        }.getOrNull()
    }
}
