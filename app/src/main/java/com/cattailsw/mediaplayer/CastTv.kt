package com.cattailsw.mediaplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.support.v4.media.session.MediaSessionCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.google.android.gms.cast.*
import com.google.android.gms.cast.tv.CastReceiverContext
import com.google.android.gms.cast.tv.media.MediaCommandCallback
import com.google.android.gms.cast.tv.media.MediaException
import com.google.android.gms.cast.tv.media.MediaLoadCommandCallback
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException

internal data class CastRequest(val id: String, val url: String, val title: String,
                                val positionMs: Long, val play: Boolean)

internal fun castRequest(data: MediaLoadRequestData): CastRequest? {
    val info = data.mediaInfo ?: return null
    val id = info.contentId
    val url = castUrl(info.contentUrl) ?: return null
    if (!castContentId.matches(id) || data.queueData != null || data.credentials != null ||
        data.credentialsType != null || data.activeTrackIds?.isNotEmpty() == true ||
        info.entity != null || !info.mediaTracks.isNullOrEmpty() || info.metadata?.hasImages() == true ||
        !info.adBreaks.isNullOrEmpty() || !info.adBreakClips.isNullOrEmpty() || info.vmapAdsRequest != null) return null
    val title = info.metadata?.getString(MediaMetadata.KEY_TITLE)?.trim()?.take(180)
    val position = if (info.streamType == MediaInfo.STREAM_TYPE_LIVE &&
        data.currentTime == MediaLoadRequestData.PLAY_POSITION_UNASSIGNED) C.TIME_UNSET
        else data.currentTime.coerceAtLeast(0)
    return CastRequest(id, url, title?.takeIf { it.isNotBlank() } ?: "Cast media", position, data.autoplay != false)
}

// Other controllers can see receiver status. Publish an opaque ID instead of the
// fetch URL, and never echo arbitrary sender metadata, headers or custom data.
internal fun CastRequest.status(live: Boolean): MediaLoadRequestData {
    val info = MediaInfo.Builder(id)
        .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
        .setMetadata(MediaMetadata().apply { putString(MediaMetadata.KEY_TITLE, title) })
        .build()
    return MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(play)
        .apply { if (positionMs >= 0) setCurrentTime(positionMs) }.build()
}

// Do not inherit the local player's file/content handlers, session cookies or disk cache.
// Apply the same destination checks to redirects, HLS keys and segments.
@androidx.annotation.OptIn(UnstableApi::class)
internal fun castSource() = OkHttpDataSource.Factory(OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .dns(object : Dns {
        override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).filterNot {
            it.isLoopbackAddress || it.isAnyLocalAddress || it.isLinkLocalAddress || it.isMulticastAddress
        }.ifEmpty { throw UnknownHostException("Unsupported Cast destination") }
    })
    .addNetworkInterceptor { chain ->
        val request = chain.request()
        val address = chain.connection()?.route()?.socketAddress?.address
        if (castUrl(request.url.toString()) == null || address == null || address.isLoopbackAddress ||
            address.isAnyLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress) {
            throw IOException("Unsupported Cast destination")
        }
        chain.proceed(request)
    }.build())

@androidx.annotation.OptIn(UnstableApi::class)
internal class CastTv(private val activity: MainActivity, private val playback: ExoHolderVM,
                      private val picture: () -> Picture) {
    private val receiver = (activity.application as CMediaPlayerApplication).receiver
    private val manager = receiver?.mediaManager
    private var session: MediaSession? = null
    private var status: MediaLoadRequestData? = null
    private var pending: ((Boolean) -> Unit)? = null
    private var waiting = false
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        waiting = false
        val complete = pending
        pending = null
        complete?.invoke(it)
    }

    private fun allowed() = Build.VERSION.SDK_INT < 37 || activity.checkSelfPermission(
        Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun failure() = MediaException(MediaError.Builder().setType(MediaError.ERROR_TYPE_LOAD_FAILED)
        .setReason(MediaError.ERROR_REASON_INVALID_REQUEST).build())

    private val load = object : MediaLoadCommandCallback() {
        override fun onLoad(senderId: String?, data: MediaLoadRequestData): Task<MediaLoadRequestData> {
            val request = runCatching { castRequest(data) }.getOrNull()
                ?: return Tasks.forException(failure())
            if (waiting || activity.isFinishing || activity.isDestroyed) return Tasks.forException(failure())
            val result = TaskCompletionSource<MediaLoadRequestData>()
            val complete: (Boolean) -> Unit = { granted ->
                if (!granted || !allowed() || activity.isFinishing || activity.isDestroyed) result.setException(failure())
                else try {
                    val report = request.status(data.mediaInfo?.streamType == MediaInfo.STREAM_TYPE_LIVE)
                    status = report
                    playback.open(Playback(request.url.toUri(), request.title, false, false,
                        source = castSource(), castId = request.id), picture(), request.positionMs, request.play)
                    manager!!.broadcastMediaStatus()
                    result.setResult(report)
                } catch (_: RuntimeException) {
                    if (playback.media?.castId == request.id) playback.close()
                    result.setException(failure())
                }
            }
            if (allowed()) complete(true) else {
                waiting = true
                pending = complete
                permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
            return result.task
        }
    }

    private fun endCast() {
        pending?.invoke(false)
        pending = null
        status = null
        if (playback.media?.castId != null) playback.close()
    }

    private val events = object : CastReceiverContext.EventCallback() {
        override fun onStopApplication() = endCast()
    }

    private val commands = object : MediaCommandCallback() {
        override fun onStop(senderId: String?, request: RequestData): Task<Void> {
            endCast()
            return Tasks.forResult(null)
        }
    }

    init {
        if (manager != null) {
            manager.setMediaLoadCommandCallback(load)
            manager.setMediaCommandCallback(commands)
            playback.castPlayerChanged = ::attach
        }
    }

    fun consume(intent: Intent): Boolean {
        if (intent.action != "com.google.android.gms.cast.tv.action.LOAD" &&
            intent.action != "com.google.android.gms.cast.tv.action.LAUNCH") return false
        // Never reuse nested intents or restore a sender's URL as a local item.
        activity.intent = Intent(activity, MainActivity::class.java)
        try {
            manager?.onNewIntent(intent)
        } catch (_: RuntimeException) {
            // Malformed external Cast intents are consumed, never sent to ACTION_VIEW.
        }
        return true
    }

    fun start() {
        receiver?.registerEventCallback(events)
        receiver?.start()
        if (playback.media?.castId != null && session == null) attach(playback.player)
    }

    fun stop() {
        if (receiver == null) return
        receiver.unregisterEventCallback(events)
        if (!activity.isChangingConfigurations) endCast()
        attach(null)
        receiver.stop()
    }

    fun destroy() {
        if (manager == null) return
        pending?.invoke(false)
        pending = null
        playback.castPlayerChanged = null
        manager.setMediaLoadCommandCallback(null)
        manager.setMediaCommandCallback(null)
        attach(null)
    }

    @Suppress("DEPRECATION")
    private fun attach(player: ExoPlayer?) {
        if (manager == null) return
        manager.setSessionCompatToken(null)
        session?.release()
        session = null
        manager.mediaStatusModifier.clear()
        if (player == null) return
        val next = castMediaSession(activity, player)
        session = next
        manager.setSessionCompatToken(MediaSessionCompat.Token.fromToken(next.platformToken))
        status?.takeIf { it.mediaInfo?.contentId == playback.media?.castId }?.let(manager::setDataFromLoad)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun castMediaSession(context: android.content.Context, player: ExoPlayer): MediaSession {
    // Preserve Media3's read-only policy for untrusted controllers.
    val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (controller.isTrusted) result.setAvailablePlayerCommands(Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TRACKS,
                Player.COMMAND_SET_SPEED_AND_PITCH
            ).build())
            return result.build()
        }
    }
    return MediaSession.Builder(context.applicationContext, player).setCallback(callback).build()
}
