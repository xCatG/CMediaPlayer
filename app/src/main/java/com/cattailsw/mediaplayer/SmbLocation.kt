package com.cattailsw.mediaplayer

internal data class SmbLocation(
    val host: String,
    val port: Int,
    val share: String,
    val folder: String
) {
    fun child(name: String): SmbLocation? {
        if (!validComponent(name)) return null
        return copy(folder = if (folder.isEmpty()) name else "$folder\\$name")
    }

    companion object {
        private val authority = Regex("""(?:\[([0-9A-Fa-f:]{2,39})\]|([A-Za-z0-9.-]{1,253}))(?::([0-9]{1,5}))?""")
        private val label = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")
        private val octet = Regex("0|[1-9][0-9]{0,2}")

        fun parse(input: String): SmbLocation? {
            val path = input.replace('\\', '/')
            val body = if (path.startsWith("smb://", ignoreCase = true)) {
                path.drop(6)
            } else {
                path.removePrefix("//")
            }
            val parts = body.removeSuffix("/").split('/')
            if (parts.size < 2 || !parts.drop(1).all(::validComponent)) return null

            val (ipv6, plain, digits) = authority.matchEntire(parts.first())?.destructured ?: return null
            val port = if (digits.isEmpty()) 445 else digits.toInt()
            if (port !in 1..65535) return null
            if (ipv6.isNotEmpty()) {
                if (!privateV6(ipv6)) return null
            } else if (!validHost(plain)) return null

            return SmbLocation(ipv6.ifEmpty { plain }, port, parts[1], parts.drop(2).joinToString("\\"))
        }

        // Address policy for DNS results and IPv4 belongs to the connection layer.
        private fun validHost(host: String): Boolean {
            val labels = host.split('.')
            if (host.any { it.isLetter() }) return labels.all(label::matches)
            return labels.size == 4 && labels.all { octet.matches(it) && it.toInt() <= 255 }
        }

        // Only hexadecimal digits and colons can reach here. No name resolution.
        private fun privateV6(host: String): Boolean = ':' in host && runCatching {
            privateSmbAddress(java.net.InetAddress.getByName(host))
        }.getOrDefault(false)
    }
}

private fun validComponent(name: String): Boolean =
    name.isNotBlank() && !name.endsWith('.') && !name.endsWith(' ') &&
        name.none { it.isISOControl() || it in "/\\:?#*\"<>|" }

private val mediaExtensions = setOf(
    "mkv", "webm", "mp4", "m4v", "mov", "3gp", "3g2", "avi", "flv", "ogv",
    "ts", "mts", "m2ts", "mpg", "mpeg", "mka", "weba", "m4a", "mp3", "aac",
    "adts", "flac", "wav", "ogg", "oga", "opus", "amr", "ac3", "eac3", "ac4"
)

internal fun smbMediaName(name: String): Boolean =
    validComponent(name) && name.lastIndexOf('.') > 0 &&
        name.substringAfterLast('.').lowercase() in mediaExtensions
