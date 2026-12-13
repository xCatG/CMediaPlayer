package com.cattailsw.mediaplayer

import android.content.Context
import android.content.res.Configuration
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.LaunchOptions
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.tv.CastReceiverOptions
import com.google.android.gms.cast.tv.ReceiverOptionsProvider

internal val castConnectEnabled get() = BuildConfig.CAST_APP_ID.isNotEmpty() &&
    BuildConfig.CAST_APP_ID != CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID

internal val Context.tvDevice get() = resources.configuration.uiMode and
    Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

class CastSenderOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(BuildConfig.CAST_APP_ID.ifEmpty {
            CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
        })
        .setLaunchOptions(LaunchOptions.Builder().setAndroidReceiverCompatible(castConnectEnabled).build())
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

class CastTvOptions : ReceiverOptionsProvider {
    override fun getOptions(context: Context) = CastReceiverOptions.Builder(context).build()
}
