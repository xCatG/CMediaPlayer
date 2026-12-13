package com.cattailsw.mediaplayer

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import java.util.Locale

// Scoped to one player. Opening the info panel never opens a file or sends a request.
@androidx.annotation.OptIn(UnstableApi::class)
internal class MediaProbe(private val item: Playback) : AnalyticsListener {
    private val type = Util.inferContentTypeForUriAndMimeType(item.uri, null)
    private val progressive = type == C.CONTENT_TYPE_OTHER
    @Volatile private var length: Long? = null
    var documentLength: Long? = null
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null

    fun observe(factory: DataSource.Factory): DataSource.Factory {
        // Playlist and segment lengths have no bearing on the size of a whole presentation.
        if (!progressive) return factory
        return DataSource.Factory {
            val upstream = factory.createDataSource()
            object : DataSource by upstream {
                override fun open(dataSpec: DataSpec): Long {
                    val bytes = upstream.open(dataSpec)
                    if (dataSpec.uri == item.uri && dataSpec.position == 0L &&
                        dataSpec.length == C.LENGTH_UNSET.toLong() && bytes > 0) {
                        length = bytes
                    }
                    return bytes
                }
            }
        }
    }

    override fun onVideoDecoderInitialized(eventTime: EventTime, decoderName: String,
                                            initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
    }

    override fun onAudioDecoderInitialized(eventTime: EventTime, decoderName: String,
                                            initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
    }

    override fun onVideoDecoderReleased(eventTime: EventTime, decoderName: String) {
        if (videoDecoder == decoderName) videoDecoder = null
    }

    override fun onAudioDecoderReleased(eventTime: EventTime, decoderName: String) {
        if (audioDecoder == decoderName) audioDecoder = null
    }

    fun snapshot(player: ExoPlayer): List<InfoSection> {
        val groups = player.currentTracks.groups
        fun selected(type: Int): Format? {
            // Adaptive groups can mark several formats as selected before the decoder starts.
            var only: Format? = null
            for (group in groups) if (group.type == type) {
                for (i in 0 until group.length) if (group.isTrackSelected(i)) {
                    if (only != null) return null
                    only = group.getTrackFormat(i)
                }
            }
            return only
        }
        val video = player.videoFormat ?: selected(C.TRACK_TYPE_VIDEO)
        val audio = player.audioFormat ?: selected(C.TRACK_TYPE_AUDIO)
        val text = selected(C.TRACK_TYPE_TEXT)
        val subtitles = groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val textCount = subtitles.sumOf { it.length }
        val live = player.isCurrentMediaItemLive
        val file = progressive && !live && player.currentManifest == null
        val size = if (file) length ?: documentLength ?: item.dlna?.sizeBytes else null
        val duration = player.contentDuration
        val serverRate = item.dlna?.bitrateBps
        val source = when {
            item.demo -> "Built-in demo"
            item.castId != null -> "Cast"
            item.source != null -> "SMB"
            item.dlna != null -> "DLNA"
            type == C.CONTENT_TYPE_HLS -> "HLS"
            !progressive -> "Adaptive stream"
            item.uri.scheme == "https" -> "HTTPS"
            item.uri.scheme == "http" -> "HTTP"
            item.uri.scheme == "content" -> "Document"
            else -> "Local file"
        }
        return buildList {
            add(section("Media") {
                row("Source", source)
                if (type == C.CONTENT_TYPE_HLS && item.dlna != null) row("Stream", "HLS")
                row("Container", containerName(video?.containerMimeType ?: audio?.containerMimeType))
                row("Duration", if (live) "Live" else MediaInfoText.duration(duration))
                row("File size", size?.let(MediaInfoText::bytes))
                if (!progressive) {
                    // Playlist rates can describe a multiplexed variant, including its audio.
                    val variant = video ?: audio
                    if (variant != null) {
                        row("Variant average", MediaInfoText.bitrate(variant.averageBitrate.toLong()))
                        row("Variant peak", MediaInfoText.bitrate(variant.peakBitrate.toLong()))
                    }
                } else if (serverRate != null) {
                    row("Server bitrate", MediaInfoText.bitrate(serverRate))
                } else if (size != null) {
                    val estimate = MediaInfoText.overallBitrate(size, duration)
                    row("Avg. total bitrate", estimate?.let(MediaInfoText::bitrate)?.let { "≈ $it" })
                }
            })
            if (video != null) add(section("Video") {
                codec(video)
                if (video.width > 0 && video.height > 0) row("Resolution", "${video.width} × ${video.height}")
                if (video.rotationDegrees > 0) row("Rotation", "${video.rotationDegrees}°")
                row("Frame rate", MediaInfoText.frameRate(video.frameRate))
                if (progressive) rates(video)
                video.colorInfo?.let { info ->
                    val transfer = when (info.colorTransfer) {
                        C.COLOR_TRANSFER_ST2084 -> "HDR (PQ)"
                        C.COLOR_TRANSFER_HLG -> "HDR (HLG)"
                        C.COLOR_TRANSFER_SDR -> "SDR"
                        C.COLOR_TRANSFER_SRGB -> "sRGB"
                        else -> null
                    }
                    val space = when (info.colorSpace) {
                        C.COLOR_SPACE_BT709 -> "BT.709"
                        C.COLOR_SPACE_BT601 -> "BT.601"
                        C.COLOR_SPACE_BT2020 -> "BT.2020"
                        else -> null
                    }
                    val depth = info.lumaBitdepth.takeIf { it > 0 }?.let { "$it-bit" }
                    row("Color", listOfNotNull(transfer, space, depth).joinToString(" · "))
                }
                row("Decoder", videoDecoder)
            })
            if (audio != null) add(section("Audio") {
                codec(audio)
                row("Language", language(audio))
                row("Channels", MediaInfoText.channels(audio.channelCount))
                row("Sample rate", MediaInfoText.sampleRate(audio.sampleRate))
                if (progressive) rates(audio)
                row("Decoder", audioDecoder)
            })
            if (textCount > 0) add(section("Subtitles") {
                row("Tracks", textCount.toString())
                val languages = subtitles.flatMap { group ->
                    (0 until group.length).mapNotNull { language(group.getTrackFormat(it)) }
                }.distinct()
                if (languages.isNotEmpty()) row("Available", languages.joinToString())
                if (text != null) {
                    row("Selected", language(text) ?: text.label ?: "On")
                    codec(text)
                } else row("Selected", "Off")
            })
        }
    }
}

internal data class InfoSection(val heading: String, val rows: List<Pair<String, String>>)

@androidx.annotation.OptIn(UnstableApi::class)
private class InfoRows {
    val values = mutableListOf<Pair<String, String>>()
    fun row(label: String, value: String?) {
        if (!value.isNullOrBlank()) values.add(label to value)
    }

    fun rates(format: Format) {
        row("Avg. bitrate", MediaInfoText.bitrate(format.averageBitrate.toLong()))
        row("Peak bitrate", MediaInfoText.bitrate(format.peakBitrate.toLong()))
    }

    fun codec(format: Format) {
        val mime = format.sampleMimeType
        val name = when (mime) {
            "video/avc" -> "H.264 / AVC"
            "video/hevc" -> "H.265 / HEVC"
            "video/dolby-vision" -> "Dolby Vision"
            "video/x-vnd.on2.vp8" -> "VP8"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/av01" -> "AV1"
            "video/mp4v-es" -> "MPEG-4 Visual"
            "audio/mp4a-latm" -> "AAC"
            "audio/mpeg" -> "MP3"
            "audio/ac3" -> "Dolby Digital"
            "audio/eac3" -> "Dolby Digital Plus"
            "audio/opus" -> "Opus"
            "audio/vorbis" -> "Vorbis"
            "audio/flac" -> "FLAC"
            "audio/raw" -> "PCM"
            "application/x-subrip" -> "SubRip"
            "text/vtt" -> "WebVTT"
            "application/x-quicktime-tx3g" -> "Timed text (tx3g)"
            "application/x-media3-cues" -> "Text cues"
            else -> mime
        }
        row("Codec", name)
        row("Codec ID", format.codecs?.takeIf { it != name })
    }
}

private fun section(name: String, body: InfoRows.() -> Unit) =
    InfoSection(name, InfoRows().apply(body).values)

private fun language(format: Format): String? {
    val code = format.language?.takeUnless { it.isBlank() || it == "und" } ?: return null
    return Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH).ifBlank { code }
}

private fun containerName(mime: String?): String? = when (mime) {
    "audio/mp4", "video/mp4" -> "MP4"
    "audio/webm", "video/webm" -> "WebM"
    "audio/x-matroska", "video/x-matroska" -> "Matroska / WebM"
    "video/mp2t" -> "MPEG-TS"
    "audio/ogg", "application/ogg" -> "Ogg"
    else -> mime
}
