package com.cattailsw.mediaplayer

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException

// Only known codec names may appear in an error. Never use a track label or an exception message.
internal fun codecName(mime: String?): String? = when (mime) {
    "video/mpeg2" -> "MPEG-2"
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
    "audio/eac3-joc" -> "Dolby Digital Plus"
    "audio/true-hd" -> "Dolby TrueHD"
    "audio/vnd.dts" -> "DTS"
    "audio/vnd.dts.hd" -> "DTS-HD"
    "audio/vnd.dts.uhd" -> "DTS:X"
    "audio/alac" -> "ALAC"
    "audio/mpeg-L2" -> "MP2"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/flac" -> "FLAC"
    "audio/raw" -> "PCM"
    "application/x-subrip" -> "SubRip"
    "text/vtt" -> "WebVTT"
    "application/x-quicktime-tx3g" -> "Timed text (tx3g)"
    "application/x-media3-cues" -> "Text cues"
    else -> null
}

internal data class CodecNotice(val title: String, val message: String, val noPicture: Boolean)

@androidx.annotation.OptIn(UnstableApi::class)
private fun unsupportedCodec(support: Int) =
    support == C.FORMAT_UNSUPPORTED_SUBTYPE || support == C.FORMAT_UNSUPPORTED_TYPE

private fun trackName(mime: String?, kind: String) =
    codecName(mime)?.let { "$it $kind" } ?: "this $kind track"

private fun missingDecoder(track: String) = "This device has no compatible decoder for $track."

// An unsupported alternative is normal. Warn only if the entire audio or video type is unavailable.
@androidx.annotation.OptIn(UnstableApi::class)
internal fun codecNotice(tracks: Tracks, disabled: Set<Int> = emptySet()): CodecNotice? {
    fun missing(type: Int, kind: String): String? {
        if (type in disabled || tracks.isTypeSelected(type)) return null
        val names = mutableSetOf<String>()
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (index in 0 until group.length) {
                val format = group.getTrackFormat(index)
                if (format.drmInitData != null || !unsupportedCodec(group.getTrackSupport(index))) return null
                names += trackName(format.sampleMimeType, kind)
            }
        }
        return when (names.size) {
            0 -> null
            1 -> names.first()
            else -> "these $kind tracks"
        }
    }
    val video = missing(C.TRACK_TYPE_VIDEO, "video")
    val audio = missing(C.TRACK_TYPE_AUDIO, "audio")
    return when {
        video != null && audio != null -> CodecNotice("No playable tracks",
            "This device has no compatible decoders for $video or $audio.", true)
        video != null -> CodecNotice(
            if (tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) "Audio only" else "Video unavailable",
            missingDecoder(video), true)
        audio != null -> CodecNotice(
            if (tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) "Video only" else "Audio unavailable",
            missingDecoder(audio), !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO))
        else -> null
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playbackMessage(error: PlaybackException): String {
    val renderer = error as? ExoPlaybackException
    val format = renderer?.rendererFormat
    val init = error.cause as? DecoderInitializationException
    val mime = format?.sampleMimeType ?: init?.mimeType
    val track = when {
        mime?.startsWith("video/") == true -> trackName(mime, "video")
        mime?.startsWith("audio/") == true -> trackName(mime, "audio")
        else -> "this media"
    }
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Open this file from a picker that grants read access."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file could not be found."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Check your connection and try again."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "The server took too long to respond."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server couldn’t provide this media."
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> "The player couldn’t read the media stream."
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> "The player couldn’t check which decoders are available for $track."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> when {
            format?.drmInitData != null || init?.secureDecoderRequired == true ->
                "The device couldn’t start a decoder for protected content."
            // Media3 1.11.1 reports NO_SUITABLE_DECODER_ERROR separately from decoder query failures.
            init?.diagnosticInfo == "androidx.media3.exoplayer.mediacodec.MediaCodecRenderer_neg_49999" ->
                missingDecoder(track)
            format != null && unsupportedCodec(renderer.rendererFormatSupport) -> missingDecoder(track)
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                "The device couldn’t start the decoder for $track."
            else -> "This device doesn’t support the format of $track."
        }
        PlaybackException.ERROR_CODE_DECODING_FAILED -> "The decoder failed while playing $track."
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "The format of $track exceeds this device’s decoding limits."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "The player doesn’t support this file format."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "The media appears to be damaged or incomplete."
        else -> "Check the file or stream and try again."
    }
}
