package com.cattailsw.mediaplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** A user-started run on the current video. Only the draw meter crosses onto the GL thread. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackBenchmark(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val history = context.getSharedPreferences("playback_benchmarks", Context.MODE_PRIVATE)
    private val tv = context.tvDevice
    private var active: Run? = null
    private val clear = Runnable { message = null }
    var running by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var latest by mutableStateOf<InfoSection?>(null)
        private set

    fun start(player: ExoPlayer, effect: CrtEffect?, hdr: Boolean, probe: MediaProbe, viewport: Size) {
        if (active != null || !player.isPlaying || player.videoFormat == null) return
        main.removeCallbacks(clear)
        val run = Run(player, effect, hdr, probe, viewport)
        active = run
        running = true
        message = "Benchmark · Warming up"
        player.addListener(run)
        player.addAnalyticsListener(run.changes)
        main.postDelayed(run, 2_000L)
    }

    fun cancel(silent: Boolean = false) {
        active?.let { finish(it, "Benchmark canceled") }
        if (silent) {
            main.removeCallbacks(clear)
            message = null
            latest = null
        }
    }

    private fun finish(run: Run, text: String) {
        if (active !== run) return
        active = null
        running = false
        run.effect?.meter = null
        main.removeCallbacks(run)
        run.player.removeListener(run)
        run.player.removeAnalyticsListener(run.changes)
        message = text
        main.postDelayed(clear, 5_000L)
    }

    private inner class Run(val player: ExoPlayer, val effect: CrtEffect?, val hdr: Boolean,
                           val probe: MediaProbe, bounds: Size) :
        Runnable, Player.Listener {
        val source = probe.sourceLabel
        val format = requireNotNull(player.videoFormat)
        val working = effect?.workingSize
        val viewport = bounds.takeIf { it.width > 0 }?.let { "${it.width} × ${it.height}" }
        val picture = effect?.picture
        val bloom = effect?.bloomActive == true
        val speed = player.playbackParameters.speed
        val gl = effect != null && !hdr
        var window: FrameWindow? = null
        var counters = player.videoDecoderCounters
        var rendered = 0
        var dropped = 0
        var inputDrops = 0
        var keyframeSkips = 0
        var decoderName: String? = null
        var decoderInits = 0
        var bufferingSince: Long? = null
        var bufferingNs = 0L
        var stalls = 0

        private fun stop() = finish(this, "Benchmark canceled")

        private fun sameInput(other: Format?) = other != null &&
            other.width == format.width && other.height == format.height &&
            other.frameRate == format.frameRate && other.sampleMimeType == format.sampleMimeType &&
            other.colorInfo == format.colorInfo

        val changes = object : AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime,
                format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                if (!sameInput(format)) stop()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) stop()
        }
        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
            if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) stop()
        }
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (playbackParameters.speed != speed) stop()
        }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo, reason: Int) {
            // The bundled 12 s demo loops. A seek invalidates the sample.
            if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                oldPosition.mediaItemIndex != newPosition.mediaItemIndex) stop()
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) stop()
            if (window == null) return
            updateBuffering(playbackState == Player.STATE_BUFFERING, System.nanoTime())
        }

        private fun updateBuffering(buffering: Boolean, now: Long) {
            if (buffering && bufferingSince == null) {
                stalls++
                bufferingSince = now
            } else if (!buffering) {
                bufferingSince?.let { bufferingNs += now - it }
                bufferingSince = null
            }
        }

        override fun run() {
            if (active !== this) return
            if (!sameInput(player.videoFormat) ||
                player.playbackParameters.speed != speed || !player.playWhenReady ||
                working != effect?.workingSize || picture != effect?.picture ||
                bloom != (effect?.bloomActive == true)) {
                stop()
                return
            }
            val sample = window
            if (sample == null) {
                counters = player.videoDecoderCounters
                decoderName = benchmarkDecoder(probe.videoDecoder)
                counters?.let {
                    it.ensureUpdated()
                    decoderInits = it.decoderInitCount
                    rendered = it.renderedOutputBufferCount
                    dropped = it.droppedBufferCount
                    inputDrops = it.droppedInputBufferCount
                    keyframeSkips = it.droppedToKeyframeCount
                }
                val start = System.nanoTime()
                window = FrameWindow(start)
                if (gl) effect?.meter = window
                updateBuffering(player.playbackState == Player.STATE_BUFFERING, start)
            }
            val now = System.nanoTime()
            val elapsed = now - requireNotNull(window).startNs
            if (sample == null || elapsed < 15_000_000_000L) {
                val remaining = (15_000_000_000L - elapsed + 999_999_999L) / 1_000_000_000L
                message = "Benchmark · $remaining s"
                main.postDelayed(this, 1_000L)
                return
            }
            effect?.meter = null
            updateBuffering(false, now)
            val decoder = player.videoDecoderCounters?.apply { ensureUpdated() }
            if (decoder !== counters || decoder?.decoderInitCount?.let { it != decoderInits } == true ||
                benchmarkDecoder(probe.videoDecoder) != decoderName) {
                stop()
                return
            }
            val codec = codecName(format.sampleMimeType)
            val output = decoder?.let { counterDelta(rendered, it.renderedOutputBufferCount) }
            val drops = decoder?.let { counterDelta(dropped, it.droppedBufferCount) }
            val inputs = decoder?.let { counterDelta(inputDrops, it.droppedInputBufferCount) }
            val skips = decoder?.let { counterDelta(keyframeSkips, it.droppedToKeyframeCount) }
            val stats = if (gl) try {
                sample.finish(now)
            } catch (_: IllegalStateException) {
                stop()
                return
            } else null
            val seconds = elapsed / 1e9
            val mode = when {
                effect == null && ColorInfo.isTransferHdr(format.colorInfo) -> "Direct (HDR input)"
                hdr -> "HDR passthrough"
                effect == null -> "Direct"
                picture?.filtered == true -> picture.mode.title
                else -> "Original (GL)"
            }
            val path = if (tv && picture?.filtered == true && picture.mode.flat && gl)
                if (bloom) "$mode + bloom" else "$mode (no bloom)" else mode
            val dims = "${format.width} × ${format.height}"
            val sourceRate = format.frameRate.takeIf { it > 0 && it.isFinite() }
            val processing = working?.takeIf { gl && it.width > 0 }?.let { "${it.width} × ${it.height}" }
            val bufferMs = bufferingNs / 1_000_000
            val rate = stats?.let { "${decimal(it.fps)} GL fps" }
                ?: output?.let { "${decimal(it / seconds)} decoder fps" } ?: "No frame count"
            val rows = buildList {
                add("Picture" to path)
                add("Test source" to source)
                add("Video codec" to (codec ?: "Unknown"))
                add("Video decoder" to (decoderName ?: "Unavailable"))
                add("Input" to (dims + (sourceRate?.let { " · ${decimal(it.toDouble())} fps" } ?: "")))
                processing?.let { add("Processing" to it) }
                viewport?.let { add("Viewport" to it) }
                add("Sample" to "${decimal(seconds)} s · ${speed}×")
                add("Throughput" to rate)
                if (stats?.medianMs != null) {
                    add("GL median / p95" to "${decimal(stats.medianMs)} / ${decimal(stats.p95Ms!!)} ms")
                    add("Longest GL gap" to "${decimal(stats.maxMs!!)} ms")
                }
                add("Decoder output" to (output?.toString() ?: "Unavailable"))
                add("Decoder drops" to (drops?.toString() ?: "Unavailable"))
                add("Of those, input drops" to (inputs?.toString() ?: "Unavailable"))
                add("Skips to keyframe" to (skips?.toString() ?: "Unavailable"))
                add("Buffering" to "$stalls · $bufferMs ms")
            }
            latest = InfoSection("Last benchmark", rows)
            // No content labels, paths, URIs, raw format strings or unvalidated component names.
            val report = JSONObject().put("atMs", System.currentTimeMillis()).put("picture", path)
                .put("videoCodec", codec).put("videoDecoder", decoderName)
                .put("droppedInputBuffers", inputs).put("keyframeSkips", skips)
                .put("source", source).put("viewport", viewport)
                .put("input", dims).put("sourceFps", sourceRate).put("processing", processing)
                .put("speed", speed.toDouble()).put("elapsedMs", elapsed / 1_000_000)
                .put("glFrames", stats?.frames).put("glFps", stats?.fps)
                .put("glMedianMs", stats?.medianMs).put("glP95Ms", stats?.p95Ms).put("glMaxMs", stats?.maxMs)
                .put("decoderOutput", output).put("decoderDrops", drops).put("stalls", stalls)
                .put("bufferMs", bufferMs)
            save(report)
            finish(this, "$rate · ${drops?.let { "$it dropped" } ?: "Drops unavailable"}")
        }
    }

    private fun save(report: JSONObject) {
        val past = runCatching { JSONArray(history.getString("runs", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val runs = JSONArray()
        for (i in maxOf(0, past.length() - 19) until past.length()) runs.put(past.get(i))
        runs.put(report)
        history.edit { putString("runs", runs.toString()) }
        if (BuildConfig.DEBUG) Log.i("CMediaBench", report.toString())
    }

    private fun decimal(v: Double) = String.format(Locale.US, "%.1f", v)
}

private val decoderComponent = Regex("(?:c2|OMX)\\.[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+")

internal fun benchmarkDecoder(component: String?) =
    component?.takeIf { it.length <= 128 && decoderComponent.matches(it) }

internal fun counterDelta(before: Int, after: Int): Int? =
    if (before >= 0 && after >= before) after - before else null
