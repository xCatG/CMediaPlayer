package com.cattailsw.mediaplayer

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlin.math.roundToInt

data class Playback(val uri: Uri, val title: String, val external: Boolean, val demo: Boolean,
                    val source: DataSource.Factory? = null, val dlna: DlnaHints? = null,
                    val castId: String? = null)

@OptIn(UnstableApi::class)
class ExoHolderVM(app: Application) : AndroidViewModel(app) {
    internal val cast by lazy { CastSender(this) }
    internal var castPlayerChanged: ((ExoPlayer?) -> Unit)? = null
    private val dataSource = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(DIGraph.okHttpClient))
    internal var probe: MediaProbe? = null
        private set
    var media by mutableStateOf<Playback?>(null)
        private set
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    internal var problemDetails: List<InfoSection> = emptyList()
        private set
    private var priorAttempts: List<InfoSection> = emptyList()
    var problem by mutableStateOf<String?>(null)
        private set
    var directOnly by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    private var resume = false
    private var speed = 1f
    private var failedVideoDecoder: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val tv = app.tvDevice
    private var requested = Picture()
    private var effect: CrtEffect? = null
    private var viewport = Size.ZERO
    internal val videoRoute get() = if (effect == null) VideoRoute.DIRECT else VideoRoute.EFFECTS
    internal var pendingRoute by mutableStateOf<VideoRoute?>(null)
        private set
    internal val benchmark = PlaybackBenchmark(app)

    internal fun startBenchmark() {
        benchmark.start(player ?: return, effect, hdrOutput, probe ?: return, viewport)
    }
    private var stopped = false
    val shouldPlay get() = resume || player?.playWhenReady == true
    var hdrOutput by mutableStateOf(false)
        private set
    var raster by mutableStateOf(Size.ZERO)
        private set

    private val listener = object : Player.Listener {
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            speed = playbackParameters.speed
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player !== this@ExoHolderVM.player) return
            if (effect == null && events.containsAny(Player.EVENT_VIDEO_SIZE_CHANGED,
                    Player.EVENT_RENDERED_FIRST_FRAME, Player.EVENT_TRACKS_CHANGED)) {
                // The direct surface has no GL callback. VideoSize already accounts for rotation.
                val size = player.videoSize
                if (size.width > 0 && size.height > 0) {
                    raster = Size((size.width * size.pixelWidthHeightRatio).roundToInt().coerceAtLeast(1),
                        size.height)
                }
            }
            if (desiredRoute != videoRoute && events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TRACKS_CHANGED)) {
                // Never release the player while it is dispatching listener events.
                main.post { if (this@ExoHolderVM.player === player && desiredRoute != videoRoute) applyPicture(requested) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            benchmark.cancel(silent = true)
            val current = player ?: return
            val item = media ?: return
            val skipEffect = effect != null &&
                (error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED)
            // Some codecs initialize successfully, then fail on the first input buffer.
            // Try another system video decoder once. Keep the media, CRT graph settings and speed.
            val format = (error as? ExoPlaybackException)?.rendererFormat
            val failed = (error.cause as? MediaCodecDecoderException)?.codecInfo?.name
            val retryDecoder = failedVideoDecoder == null && failed != null &&
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED &&
                format?.sampleMimeType?.startsWith("video/") == true && format.drmInitData == null
            val report = Diagnostics.playback(item, error, current.currentPosition)
            if (skipEffect || retryDecoder) {
                val history = report.mapIndexed { index, section ->
                    if (index == 0) section.copy(heading = "Previous attempt") else section
                } + priorAttempts
                // Wait for the current listener dispatch to finish before releasing the player.
                val position = current.currentPosition
                main.post {
                    if (player === current && cast.remote == null) {
                        open(item, requested, position, shouldPlay,
                            direct = directOnly || skipEffect, excludeDecoder = failedVideoDecoder ?: failed)
                        priorAttempts = history
                    }
                }
            } else {
                problemDetails = report + priorAttempts
                problem = playbackMessage(error)
            }
        }
    }

    fun open(item: Playback, picture: Picture, position: Long = 0, play: Boolean = true,
             direct: Boolean = false, excludeDecoder: String? = null) {
        val knownSize = if (media === item) probe?.documentLength else null
        val tracks = if (media === item) player?.trackSelectionParameters else null
        close()
        media = item
        requested = picture
        directOnly = direct
        failedVideoDecoder = excludeDecoder
        val app = getApplication<Application>()
        val renderers = DefaultRenderersFactory(app).setEnableDecoderFallback(true)
        if (excludeDecoder != null) {
            renderers.setMediaCodecSelector { mime, secure, tunneling ->
                val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (secure || !mime.startsWith("video/")) codecs
                else codecs.filterNot { it.name == excludeDecoder }.sortedByDescending { it.softwareOnly }
            }
        }
        val info = MediaProbe(item).apply { documentLength = knownSize }
        probe = info
        val next = ExoPlayer.Builder(app, renderers)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setMediaSourceFactory(DefaultMediaSourceFactory(info.observe(item.source ?: dataSource)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = next
        if (tracks != null) next.trackSelectionParameters = tracks
        next.setPlaybackSpeed(speed)
        next.addListener(listener)
        next.addAnalyticsListener(info)
        next.repeatMode = if (item.demo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val input = if (item.castId == null) MediaItem.fromUri(item.uri) else
            MediaItem.Builder().setUri(item.uri).setMediaId(item.castId)
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(item.title).build()).build()
        if (position == C.TIME_UNSET) next.setMediaItem(input)
        else next.setMediaItem(input, position.coerceAtLeast(0))
        // Install once before prepare. Each callback is scoped to this player.
        if (videoRoute(tv, picture, direct) == VideoRoute.EFFECTS) {
            val crt = CrtEffect(picture,
                onHdr = { hdr -> main.post {
                    if (player === next && hdrOutput != hdr) {
                        benchmark.cancel()
                        hdrOutput = hdr
                    }
                } },
                onRaster = { size -> main.post { if (player === next) raster = size } })
            effect = crt
            next.setVideoEffects(listOf(crt))
        }
        resume = play && stopped
        next.playWhenReady = play && !stopped
        next.prepare()
        if (item.castId != null) castPlayerChanged?.invoke(next)
    }

    fun viewport(width: Int, height: Int) {
        val bounds = Size(width, height)
        if (viewport != bounds) benchmark.cancel()
        viewport = bounds
        effect?.viewport = bounds
    }

    private val desiredRoute get() = videoRoute(tv, requested, directOnly)

    fun applyPicture(picture: Picture) {
        val current = player ?: return
        if (requested != picture) benchmark.cancel()
        requested = picture
        // Wait for video before a new route decision. Retain a focused restart button
        // through transient rebuffering on an already confirmed non-seekable stream.
        val target = desiredRoute
        pendingRoute = when {
            target == videoRoute -> null
            current.playbackState == Player.STATE_BUFFERING -> pendingRoute
            current.playbackState != Player.STATE_READY ||
                !current.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) -> null
            canSwitchVideoRoute(current.isCurrentMediaItemSeekable, current.isCurrentMediaItemLive,
                current.isCurrentMediaItemDynamic) -> {
                changeRoute(current.currentPosition)
                return
            }
            else -> target
        }
        // Never silently rewind live or non-seekable streams. An active graph can still
        // display an unfiltered image until the viewer explicitly restarts the stream.
        val crt = effect ?: return
        if (crt.picture == picture) return
        crt.picture = picture
        if (!current.playWhenReady && current.isCurrentMediaItemSeekable && current.videoFormat != null) {
            // A same-millisecond seek is a no-op in ExoPlayerImplInternal. Seek away
            // and back in one dispatch so repeated adjustments cannot move the playhead.
            val position = current.currentPosition
            current.seekTo(if (position > 0) position - 1 else 1)
            current.seekTo(position)
        }
    }

    internal fun restartForPicture() {
        val current = player ?: return
        if (pendingRoute != desiredRoute || !current.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) return
        if (canSwitchVideoRoute(current.isCurrentMediaItemSeekable, current.isCurrentMediaItemLive,
                current.isCurrentMediaItemDynamic)) {
            applyPicture(requested)
        } else {
            changeRoute(C.TIME_UNSET)
        }
    }

    private fun changeRoute(position: Long) {
        val item = media ?: return
        val history = priorAttempts
        open(item, requested, position, shouldPlay, excludeDecoder = failedVideoDecoder)
        priorAttempts = history
    }

    internal fun pauseForCast() {
        resume = false
        player?.pause()
    }

    fun background() {
        stopped = true
        resume = shouldPlay
        player?.pause()
    }

    fun foreground() {
        stopped = false
        if (resume && cast.remote == null) player?.play()
        resume = false
    }

    fun close() {
        benchmark.cancel(silent = true)
        cast.clearItem()
        if (media?.castId != null) castPlayerChanged?.invoke(null)
        player?.removeListener(listener)
        player?.release()
        player = null
        probe = null
        media = null
        problemDetails = emptyList()
        priorAttempts = emptyList()
        problem = null
        playing = false
        effect = null
        viewport = Size.ZERO
        pendingRoute = null
        raster = Size.ZERO
        hdrOutput = false
        directOnly = false
        resume = false
    }

    override fun onCleared() {
        cast.dispose()
        close()
    }
}
