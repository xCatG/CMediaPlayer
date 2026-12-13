package com.cattailsw.mediaplayer

import java.io.IOException
import java.io.StringReader
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.Proxy
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.xml.parsers.SAXParserFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

data class DlnaServer(val title: String, val controlUrl: String, val serviceType: String)
data class DlnaHints(val sizeBytes: Long? = null, val bitrateBps: Long? = null, val mime: String? = null)
data class DlnaItem(
    val title: String,
    val id: String,
    val url: String?,
    val hints: DlnaHints = DlnaHints()
)
data class DlnaPage(
    val items: List<DlnaItem>,
    val nextOffset: Int?,
    val serverEmpty: Boolean = false
)

internal class DlnaFailure(val detail: String?) : IOException("DLNA server unavailable or invalid response")

private fun dlnaFailure(error: Exception) = error as? DlnaFailure ?: DlnaFailure(Diagnostics.network(error))

// Keep working peers even when other advertised descriptions are stale.
internal fun describedServers(results: List<Result<DlnaServer>>): List<DlnaServer> {
    val servers = results.mapNotNull { it.getOrNull() }.distinctBy { it.controlUrl }
    if (servers.isEmpty()) results.firstOrNull()?.exceptionOrNull()?.let { throw it }
    return servers
}

class DlnaClient(private val client: OkHttpClient) {
    private val http = client.newBuilder()
        // Do not borrow an idle connection from Media3 on the same server.
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .cache(null)
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun discover(): List<DlnaServer> = onIo {
        val locations = linkedSetOf<HttpUrl>()
        MulticastSocket(0).use { socket ->
            socket.timeToLive = 1
            socket.soTimeout = 150
            val search = DlnaWire.search.toByteArray(Charsets.US_ASCII)
            val group = InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 255.toByte(), 250.toByte()))
            socket.send(DatagramPacket(search, search.size, group, 1900))
            val buffer = ByteArray(8193)
            val start = System.nanoTime()
            var packets = 0
            while (locations.size < 8 && packets < 128 && System.nanoTime() - start < 2_400_000_000L) {
                currentCoroutineContext().ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                packets++
                if (packet.length == buffer.size) continue
                val reply = String(buffer, 0, packet.length, Charsets.US_ASCII)
                DlnaWire.location(reply, packet.address.hostAddress ?: continue)?.let { locations.add(it) }
            }
        }
        coroutineScope {
            val descriptions = locations.map { url ->
                async {
                    try {
                        Result.success(describe(url.toString()))
                    } catch (error: IOException) {
                        Result.failure(error)
                    }
                }
            }.awaitAll()
            describedServers(descriptions)
        }
    }

    suspend fun describe(location: String): DlnaServer = onIo {
        val url = DlnaWire.endpoint(location)
        val xml = fetch(Request.Builder().url(url).build(), 256 * 1024L)
        DlnaWire.description(url, xml)
    }

    suspend fun browse(server: DlnaServer, objectId: String, offset: Int = 0): DlnaPage = onIo {
        val url = DlnaWire.endpoint(server.controlUrl)
        val xml = DlnaWire.envelope(server.serviceType, objectId, offset)
        val request = Request.Builder().url(url)
            .header("SOAPAction", "\"${server.serviceType}#Browse\"")
            .post(xml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        DlnaWire.page(url, fetch(request, 1024 * 1024L), offset)
    }

    private suspend fun <T> onIo(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            throw dlnaFailure(error)
        }
    }

    private suspend fun fetch(request: Request, limit: Long): String = suspendCancellableCoroutine { cont ->
        // Some DLNA servers close an HTTP/1.1 socket without announcing it.
        // Keep description and Browse requests independent. Media playback uses its own client.
        val call = http.newCall(request.newBuilder().header("Connection", "close").build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(dlnaFailure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                val xml = try {
                    response.use {
                        if (!it.isSuccessful) throw DlnaFailure(Diagnostics.network(status = it.code))
                        require(it.body.contentLength() <= limit)
                        val source = it.body.source()
                        require(!source.request(limit + 1)) // Includes chunked and decompressed bodies.
                        source.readUtf8()
                    }
                } catch (error: Exception) {
                    cont.resumeWithException(dlnaFailure(error))
                    return
                }
                cont.resume(xml)
            }
        })
    }
}

internal object DlnaWire {
    const val search = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
    private const val PAGE_SIZE = 64
    private val okStatus = Regex("HTTP/1\\.[01] 200(?: .*)?")
    private val absoluteHost = Regex("""^https?://(\[::1\]|[^:/?#@]+)(?=[:/?]|$)""", RegexOption.IGNORE_CASE)
    private val mediaServer = Regex("urn:schemas-upnp-org:device:MediaServer:[1-9][0-9]*", RegexOption.IGNORE_CASE)
    private val directory = Regex("urn:schemas-upnp-org:service:ContentDirectory:[1-9][0-9]*", RegexOption.IGNORE_CASE)

    fun privateIp(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        for (part in parts) {
            val octet = part.toIntOrNull() ?: return false
            if (octet !in 0..255 || octet.toString() != part) return false
        }
        return parts[0] == "10" || (parts[0] == "172" && parts[1].toInt() in 16..31) ||
            (parts[0] == "192" && parts[1] == "168")
    }

    fun location(reply: String, sender: String): HttpUrl? {
        if (!privateIp(sender)) return null
        val lines = reply.lineSequence().takeWhile { it.isNotBlank() }.toList()
        if (!okStatus.matches(lines.firstOrNull() ?: return null)) return null
        fun header(name: String) = lines.singleOrNull { it.substringBefore(':').equals(name, true) }
            ?.substringAfter(':')?.trim()
        if (!mediaServer.matches(header("ST") ?: return null)) return null
        return safeUrl(header("Location") ?: return null)?.takeIf { it.host == sender }
    }

    fun endpoint(value: String) = requireNotNull(safeUrl(value)) { "Invalid DLNA endpoint" }

    // Devices frequently use separate ports for XML, control and media.
    private fun safeUrl(value: String, base: HttpUrl? = null): HttpUrl? {
        if (value.length > 8192 || value.isBlank() || value.any { it < ' ' || it == '\\' }) return null
        val url = if (base == null) value.toHttpUrlOrNull() else base.resolve(value)
        if (url == null || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return null
        if (url.toString().length > 8192) return null
        if (base != null) return url.takeIf { it.host == base.host }
        // Reject ambiguous numeric addresses even if the HTTP parser normalized them.
        val literal = absoluteHost.find(value)?.groupValues?.get(1) ?: return null
        if (!literal.removeSurrounding("[", "]").equals(url.host, true)) return null
        return url.takeIf { privateIp(it.host) || it.host in listOf("localhost", "127.0.0.1", "::1") }
    }

    fun description(location: HttpUrl, xml: String): DlnaServer {
        val root = parse(xml)
        val base = root.value("URLBase").takeIf { it.isNotEmpty() }
            ?.let { requireNotNull(safeUrl(it, location)) } ?: location
        for (device in root.descendants("device")) {
            val type = device.value("deviceType")
            if (type.isNotEmpty() && !mediaServer.matches(type)) continue
            val services = device.child("serviceList") ?: continue
            for (service in services.children) {
                val kind = service.value("serviceType")
                if (service.name != "service" || !directory.matches(kind)) continue
                val url = safeUrl(service.value("controlURL"), base) ?: continue
                return DlnaServer(device.value("friendlyName").ifEmpty { location.host }, url.toString(), kind)
            }
        }
        throw IOException("No compatible ContentDirectory")
    }

    fun envelope(service: String, id: String, offset: Int): String {
        require(directory.matches(service) && offset >= 0 && id.length in 1..4096)
        require(id.none { it < ' ' && it !in "\t\r\n" })
        val escaped = id.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;").replace("\r", "&#13;")
        return """<?xml version="1.0" encoding="utf-8"?>
            |<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            |<s:Body><u:Browse xmlns:u="$service">
            |<ObjectID>$escaped</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
            |<Filter>*</Filter><StartingIndex>$offset</StartingIndex><RequestedCount>$PAGE_SIZE</RequestedCount>
            |<SortCriteria/></u:Browse></s:Body></s:Envelope>""".trimMargin()
    }

    fun page(control: HttpUrl, xml: String, offset: Int): DlnaPage {
        val response = requireNotNull(parse(xml).child("Body")?.child("BrowseResponse"))
        val result = requireNotNull(response.child("Result"))
        val didl = result.child("DIDL-Lite") ?: result.text.toString().trim().takeIf { it.isNotEmpty() }?.let(::parse)
        require(didl == null || didl.name == "DIDL-Lite")
        val rows = didl?.children.orEmpty().filter { it.name == "container" || it.name == "item" }
        val items = rows.mapNotNull { row ->
            val id = row.id?.takeIf { it.length in 1..4096 } ?: return@mapNotNull null
            val title = row.value("title").ifEmpty { "Untitled" }
            if (row.name == "container") return@mapNotNull DlnaItem(title, id, null)
            val (url, res) = resource(row, control) ?: return@mapNotNull null
            DlnaItem(title, id, url, res.hints())
        }
        // StartingIndex counts server rows, including images and unsupported media.
        val returned = response.value("NumberReturned").toIntOrNull()
        val count = returned ?: rows.size
        val total = response.value("TotalMatches").toLongOrNull()
        val end = offset.toLong() + count
        val more = if (total == null) count >= PAGE_SIZE else end < total
        val next = if (rows.isNotEmpty() && count > 0 && more && end <= Int.MAX_VALUE) end.toInt() else null
        // Unsupported resources can also leave items empty. Only trust explicit first-page counts.
        val serverEmpty = offset == 0 && returned == 0 && total == 0L &&
            didl?.children.isNullOrEmpty() && (didl != null || result.children.isEmpty())
        return DlnaPage(items, next, serverEmpty)
    }

    private val mediaExtensions = setOf("mp3", "aac", "flac", "m4a", "wav", "ogg", "opus", "wma",
        "mp4", "m4v", "mkv", "mpeg", "mpg", "ts", "m2ts", "webm", "mov", "avi", "wmv", "m3u8")

    private fun resource(row: Node, base: HttpUrl): Pair<String, Node>? {
        val kind = row.value("class").lowercase()
        var fallback: Pair<String, Node>? = null
        for (res in row.children) {
            if (res.name != "res") continue
            val url = safeUrl(res.text.toString().trim(), base) ?: continue
            val info = res.protocol.orEmpty().lowercase().split(':', limit = 4)
            if (info[0] !in listOf("", "*", "http-get", "https-get")) continue
            val mime = info.getOrNull(2).orEmpty().substringBefore(';').trim()
            val ext = url.pathSegments.last().substringAfterLast('.', "").lowercase()
            if (mime.startsWith("image/") || ext in listOf("jpg", "jpeg", "png", "gif", "webp", "bmp")) continue
            if (mime.startsWith("audio/") || mime.startsWith("video/") ||
                mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl") return url.toString() to res
            if (fallback == null && mime in listOf("", "*", "application/octet-stream") &&
                (ext in mediaExtensions || kind.startsWith("object.item.audioitem") ||
                    kind.startsWith("object.item.videoitem"))) fallback = url.toString() to res
        }
        return fallback
    }

    private class Node(
        val name: String,
        val id: String? = null,
        val protocol: String? = null,
        private val size: String? = null,
        private val bitrate: String? = null
    ) {
        val children = mutableListOf<Node>()
        val text = StringBuilder()
        fun hints() = DlnaHints(
            sizeBytes = size?.trim()?.toLongOrNull()?.takeIf { it > 0 },
            // UPnP ContentDirectory v2 p. 121: res@bitrate is an unsigned int in bytes/s.
            bitrateBps = bitrate?.trim()?.toUIntOrNull()?.toLong()?.takeIf { it > 0 }?.times(8L),
            mime = protocol?.split(':', limit = 4)?.getOrNull(2)?.substringBefore(';')?.trim()?.lowercase()
                ?.let { castMime("", it, null) }
        )
        fun child(name: String) = children.firstOrNull { it.name == name }
        fun value(name: String) = child(name)?.text?.toString()?.trim().orEmpty()
        fun descendants(name: String): Sequence<Node> = sequence {
            if (this@Node.name == name) yield(this@Node)
            for (child in children) yieldAll(child.descendants(name))
        }
    }

    // Feed characters, never a URL or autodetected byte stream. Android SAX providers
    // differ in their support for the optional disallow-doctype-decl feature.
    private fun parse(xml: String): Node {
        require(!xml.contains("<!DOCTYPE", true) && !xml.contains("<!ENTITY", true) && '\u0000' !in xml)
        val document = Node("")
        val stack = mutableListOf(document)
        var elements = 0
        val handler = object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw SAXException("External reference")

            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                require(stack.size <= 40 && ++elements <= 12000 && attrs.length <= 128)
                val name = qName.substringAfterLast(':')
                val node = Node(
                    name, attrs.getValue("id"), attrs.getValue("protocolInfo"),
                    size = if (name == "res") attrs.getValue("size") else null,
                    bitrate = if (name == "res") attrs.getValue("bitrate") else null
                )
                stack.last().children.add(node)
                stack.add(node)
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                stack.last().text.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                stack.removeAt(stack.lastIndex)
            }
        }
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
        parser.parse(InputSource(StringReader(xml.removePrefix("\uFEFF"))), handler)
        return document.children.single()
    }
}
