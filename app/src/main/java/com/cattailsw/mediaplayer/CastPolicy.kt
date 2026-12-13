package com.cattailsw.mediaplayer

import okhttp3.HttpUrl.Companion.toHttpUrl

// This check never resolves a host or opens a stream. DNS answers get a separate
// check on the TV, including requests made for playlist segments and keys.
internal fun castUrl(value: String?): String? {
    val url = streamAddress(value ?: return null)?.toHttpUrl() ?: return null
    val host = url.host.trimEnd('.')
    if (host.isEmpty() || host == "localhost" || host.endsWith(".localhost") ||
        host == "::" || host == "::1" || host.startsWith("fe80:")) return null
    val parts = host.split('.')
    if (parts.all { part -> part.all { it in '0'..'9' } || part.startsWith("0x") }) {
        if (parts.size != 4 || parts.any { part ->
                val n = part.toIntOrNull()
                n == null || n !in 0..255 || n.toString() != part
            }) return null
        if (parts.first().toInt() in setOf(0, 127) || parts.first().toInt() >= 224 ||
            host.startsWith("169.254.")) return null
    }
    return url.newBuilder().fragment(null).build().toString()
}

private val containers = mapOf(
    "m3u8" to "application/vnd.apple.mpegurl", "mp4" to "video/mp4", "m4v" to "video/mp4",
    "mkv" to "video/x-matroska", "webm" to "video/webm", "mpeg" to "video/mpeg",
    "mpg" to "video/mpeg", "ts" to "video/mp2t", "mov" to "video/quicktime",
    "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "flac" to "audio/flac",
    "wav" to "audio/wav", "aac" to "audio/aac", "ogg" to "audio/ogg", "opus" to "audio/ogg"
)

internal fun castMime(path: String, videoMime: String?, audioMime: String?): String? =
    containers[path.substringAfterLast('.', "").lowercase()]
        ?: listOfNotNull(videoMime, audioMime).firstOrNull { it in containers.values }

// Each load has its own ID even when the same URL is sent again.
internal val castContentId = Regex("cmedia-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

internal enum class CastMatch { WAIT, OWN, REPLACED }

internal class CastTicket(val id: String) {
    var accepted = false
    var active = false
        private set

    fun observe(contentId: String?): CastMatch {
        if (!accepted) return CastMatch.WAIT
        if (contentId == id) {
            active = true
            return CastMatch.OWN
        }
        return if (active) CastMatch.REPLACED else CastMatch.WAIT
    }
}
