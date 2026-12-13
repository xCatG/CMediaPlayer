package com.cattailsw.mediaplayer

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.*
import com.google.android.gms.cast.framework.*
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import java.util.UUID
import java.util.concurrent.ForkJoinPool

internal fun castEligible(item: Playback?, tv: Boolean) = !tv && item != null &&
    item.source == null && !item.demo && item.castId == null && castUrl(item.uri.toString()) != null

internal data class CastPlayback(
    val device: String, val position: Long, val duration: Long = 0,
    val playing: Boolean = false, val busy: Boolean = true, val connected: Boolean = true
)

@androidx.annotation.OptIn(UnstableApi::class)
internal fun castLoad(id: String, url: String, title: String, mime: String?,
                      live: Boolean, position: Long, play: Boolean): MediaLoadRequestData {
    val info = MediaInfo.Builder(id).setContentUrl(url)
        .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
        .setMetadata(MediaMetadata().apply { putString(MediaMetadata.KEY_TITLE, title.take(180)) })
        .apply { if (mime != null) setContentType(mime) }
        .build()
    return MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(play)
        .apply { if (!live) setCurrentTime(position.coerceAtLeast(0)) }.build()
}

// Owned by the playback ViewModel. No Activity, dialog or Surface references here.
// Connecting or resuming a session never reveals a URL. Only send() can do that.
@androidx.annotation.OptIn(UnstableApi::class)
internal class CastSender(private val local: ExoHolderVM) : SessionManagerListener<CastSession> {
    var context by mutableStateOf<CastContext?>(null)
        private set
    var destination by mutableStateOf<CastSession?>(null)
        private set
    var remote by mutableStateOf<CastPlayback?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var connecting by mutableStateOf(false)
        private set
    private var disposed = false
    private val handler = Handler(Looper.getMainLooper())
    private var client: RemoteMediaClient? = null
    private var ticket: CastTicket? = null
    private var waitingForStatus = false
    private val timeout = Runnable {
        if (ticket != null) fail("The TV didn’t confirm playback. Check the TV and try again.")
    }
    private fun expectStatus() {
        handler.removeCallbacks(timeout)
        waitingForStatus = true
        handler.postDelayed(timeout, 35_000)
    }

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = update()
    }
    private val progress = RemoteMediaClient.ProgressListener { _, _ -> update() }

    fun initialize() {
        if (disposed || context != null || connecting) return
        connecting = true
        val task = runCatching {
            CastContext.getSharedInstance(local.getApplication<Application>(), ForkJoinPool.commonPool())
        }.getOrNull()
        if (task == null) return unavailable()
        task.addOnCompleteListener { result ->
            if (disposed) return@addOnCompleteListener
            if (!result.isSuccessful) return@addOnCompleteListener unavailable()
            runCatching {
                val manager = result.result.sessionManager
                manager.addSessionManagerListener(this, CastSession::class.java)
                destination = manager.currentCastSession?.takeIf { it.isConnected }
                context = result.result
                connecting = false
            }.onFailure { unavailable() }
        }
    }

    private fun unavailable() {
        connecting = false
        error = "Cast is unavailable. Check Google Play services and your network."
    }

    fun send(target: CastSession, item: Playback) {
        val player = local.player ?: return
        val url = castUrl(item.uri.toString()) ?: return
        if (item !== local.media || item.source != null || item.demo || ticket != null) return
        val channel = target.remoteMediaClient
        if (destination !== target || !target.isConnected || channel == null) return unavailable()
        val mime = castMime(item.uri.path.orEmpty(), player.videoFormat?.containerMimeType,
            player.audioFormat?.containerMimeType) ?: item.dlna?.mime
        val live = player.isCurrentMediaItemLive
        val position = if (live) 0L else player.currentPosition.coerceAtLeast(0)
        val attempt = CastTicket("cmedia-" + UUID.randomUUID())
        val request = castLoad(attempt.id, url, item.title, mime, live, position, local.shouldPlay)
        local.pauseForCast()
        ticket = attempt
        remote = CastPlayback(target.castDevice?.friendlyName ?: "TV", position)
        bind(channel)
        expectStatus()
        try {
            channel.load(request).setResultCallback { result ->
                if (ticket !== attempt) return@setResultCallback
                if (!result.status.isSuccess) fail("The TV couldn’t load this stream. Check its format and network access.")
                else {
                    attempt.accepted = true
                    update()
                }
            }
        } catch (_: RuntimeException) {
            fail("Couldn’t start playback on the TV.")
        }
    }

    private fun bind(next: RemoteMediaClient?) {
        if (client === next) return
        client?.unregisterCallback(callback)
        client?.removeProgressListener(progress)
        client = next
        next?.registerCallback(callback)
        next?.addProgressListener(progress, 1000L)
    }

    private fun update() {
        val channel = client ?: return
        val attempt = ticket ?: return
        val status = channel.mediaStatus ?: run {
            if (attempt.active) detach()
            return
        }
        when (attempt.observe(status.mediaInfo?.contentId)) {
            CastMatch.WAIT -> return
            CastMatch.REPLACED -> return fail("Another item is now playing on the TV.")
            CastMatch.OWN -> Unit
        }
        val current = remote ?: return
        if (status.playerState == MediaStatus.PLAYER_STATE_IDLE) {
            if (status.idleReason == MediaStatus.IDLE_REASON_ERROR) fail("The TV couldn’t play this format or reach the stream.")
            else if (status.idleReason != MediaStatus.IDLE_REASON_NONE) detach()
            else if (!waitingForStatus) expectStatus()
            return
        }
        if (!channel.isPlaying && !channel.isPaused && !channel.isBuffering) {
            if (!waitingForStatus) expectStatus()
            return
        }
        waitingForStatus = false
        handler.removeCallbacks(timeout)
        remote = current.copy(position = channel.approximateStreamPosition.coerceAtLeast(0),
            duration = if (channel.isLiveStream) 0 else channel.streamDuration.coerceAtLeast(0),
            playing = channel.isPlaying, busy = channel.isBuffering, connected = true)
    }

    private fun owned(): RemoteMediaClient? = client?.takeIf {
        ticket?.active == true && it.mediaInfo?.contentId == ticket?.id && destination?.isConnected == true
    }

    fun toggle() {
        val active = owned() ?: return
        if (active.isPlaying) active.pause() else active.play()
    }

    fun seek(position: Long) {
        val duration = remote?.duration ?: return
        if (duration > 0) owned()?.seek(MediaSeekOptions.Builder()
            .setPosition(position.coerceIn(0, duration)).build())
    }

    private fun fail(message: String) {
        detach()
        error = message
    }

    private fun detach() {
        val last = remote
        val restore = ticket?.active == true
        ticket = null
        waitingForStatus = false
        handler.removeCallbacks(timeout)
        bind(null)
        remote = null
        if (last != null && restore && last.duration > 0) {
            local.player?.takeIf { it.isCurrentMediaItemSeekable }?.seekTo(last.position)
        }
    }

    fun disconnect() {
        val stop = ticket != null && (client?.mediaInfo == null || client?.mediaInfo?.contentId == ticket?.id)
        detach()
        connecting = false
        context?.sessionManager?.endCurrentSession(stop)
        destination = null
    }

    fun clearItem() {
        if (ticket != null) disconnect()
        error = null
    }

    fun dispose() {
        disposed = true
        context?.sessionManager?.removeSessionManagerListener(this, CastSession::class.java)
        detach()
    }

    override fun onSessionStarting(session: CastSession) { connecting = true }
    override fun onSessionStarted(session: CastSession, sessionId: String) {
        connecting = false
        if (destination !== session) detach()
        destination = session
    }

    override fun onSessionResuming(session: CastSession, sessionId: String) { connecting = true }
    override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
        connecting = false
        destination = session
        if (ticket != null) {
            val channel = session.remoteMediaClient
            val attempt = ticket
            bind(channel)
            expectStatus()
            channel?.requestStatus()?.setResultCallback {
                if (attempt === ticket && client === channel && it.status.isSuccess) update()
            }
        }
    }

    override fun onSessionSuspended(session: CastSession, reason: Int) {
        if (destination !== session) return
        bind(null)
        if (ticket != null) expectStatus()
        remote = remote?.copy(connected = false, busy = true)
    }

    override fun onSessionEnding(session: CastSession) = Unit
    override fun onSessionEnded(session: CastSession, errorCode: Int) {
        if (destination !== session) return
        connecting = false
        destination = null
        detach()
    }

    override fun onSessionStartFailed(session: CastSession, errorCode: Int) {
        connecting = false
        fail("Couldn’t connect to this TV. Check that both devices are on the same network.")
    }

    override fun onSessionResumeFailed(session: CastSession, errorCode: Int) {
        connecting = false
        destination = null
        fail("The TV connection was lost. Local playback is paused.")
    }
}
