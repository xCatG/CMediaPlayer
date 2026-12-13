package com.cattailsw.mediaplayer

import android.media.MediaCodec
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import com.hierynomus.mssmb2.SMBApiException

// Use structured fields only. Exception text, request data, media tags and response
// bodies may contain credentials or personal paths. Never retain the Throwable.
@androidx.annotation.OptIn(UnstableApi::class)
internal object Diagnostics {
    private val identifier = Regex("[A-Za-z0-9._-]{1,128}")
    private val mime = Regex("(audio|video|application|text)/[A-Za-z0-9.+_-]{1,64}")

    private fun Throwable.chain() = generateSequence(this) { it.cause }.take(8).toList()
    private fun List<Throwable>.names() = map { it.javaClass.simpleName }
        .filter { it.matches(identifier) }.distinct().joinToString(" → ")

    fun network(error: Throwable? = null, status: Int? = null): String? {
        val causes = error?.chain().orEmpty()
        val smb = causes.filterIsInstance<SMBApiException>().firstOrNull()
        val protocol = when {
            status != null -> "HTTP $status"
            smb != null -> "${smb.status.name} (0x${smb.statusCode.toString(16).uppercase()})"
            else -> null
        }
        return listOfNotNull(protocol, causes.names().ifBlank { null }).joinToString(" · ").ifBlank { null }
    }

    fun playback(item: Playback, error: PlaybackException, positionMs: Long): List<InfoSection> {
        val causes = error.chain()
        val renderer = error as? ExoPlaybackException
        val source = when {
            item.demo -> "Built-in demo"
            item.dlna != null -> "DLNA"
            item.castId != null -> "Cast"
            item.source != null -> "SMB"
            item.uri.scheme == "http" -> "HTTP"
            item.uri.scheme == "https" -> "HTTPS"
            item.uri.scheme == "content" -> "Document"
            else -> "Local file"
        }
        val rows = mutableListOf<Pair<String, String>>()
        fun row(key: String, value: String?) {
            if (!value.isNullOrBlank()) rows += key to value
        }
        row("Source", source)
        row("Position", "$positionMs ms")
        row("Media3", "${error.errorCodeName} (${error.errorCode})")
        val http = causes.filterIsInstance<HttpDataSourceException>().firstOrNull()
        if (http != null) {
            val stage = when (http.type) {
                HttpDataSourceException.TYPE_OPEN -> "Open"
                HttpDataSourceException.TYPE_READ -> "Read"
                HttpDataSourceException.TYPE_CLOSE -> "Close"
                else -> "Transfer"
            }
            row("Request", "$stage · byte ${http.dataSpec.position}")
            if (http is InvalidResponseCodeException) row("Response", "HTTP ${http.responseCode}")
        }
        row("SMB", causes.filterIsInstance<SmbFailure>().firstOrNull()?.detail)
        row("Causes", causes.names())
        val decoder = mutableListOf<Pair<String, String>>()
        fun field(key: String, value: String?) {
            if (value != null && value.matches(identifier)) decoder += key to value
        }
        field("Renderer", renderer?.rendererName)
        renderer?.rendererFormat?.let { format ->
            format.sampleMimeType?.takeIf { it.matches(mime) }?.let { decoder += "Input" to it }
            if (format.width > 0 && format.height > 0) decoder += "Resolution" to "${format.width} × ${format.height}"
            if (format.channelCount > 0) decoder += "Channels" to format.channelCount.toString()
            if (format.sampleRate > 0) decoder += "Sample rate" to "${format.sampleRate} Hz"
            decoder += "Support" to Util.getFormatSupportString(renderer.rendererFormatSupport)
        }
        val init = causes.filterIsInstance<DecoderInitializationException>().firstOrNull()
        val failed = causes.filterIsInstance<MediaCodecDecoderException>().firstOrNull()
        val codec = causes.filterIsInstance<MediaCodec.CodecException>().firstOrNull()
        field("Decoder", init?.codecInfo?.name ?: failed?.codecInfo?.name)
        field("Diagnostic", codec?.diagnosticInfo ?: failed?.diagnosticInfo ?: init?.diagnosticInfo)
        if (codec != null) {
            decoder += "Codec error" to codec.errorCode.toString()
            decoder += "Recoverable" to if (codec.isRecoverable) "Yes" else "No"
            decoder += "Transient" to if (codec.isTransient) "Yes" else "No"
        }
        return buildList {
            add(InfoSection("Playback", rows))
            if (decoder.isNotEmpty()) add(InfoSection("Decoder", decoder))
        }
    }

    @Composable
    fun DetailsButton(sections: List<InfoSection>) {
        if (sections.isEmpty()) return
        var open by remember(sections) { mutableStateOf(false) }
        TextButton({ open = true }, Modifier.focusRing()) { Text("Details") }
        if (open) InfoDialog("Error details", sections) { open = false }
    }
}
