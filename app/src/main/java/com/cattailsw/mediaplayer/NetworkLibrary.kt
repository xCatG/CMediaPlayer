package com.cattailsw.mediaplayer

import android.app.Application
import android.net.wifi.WifiManager
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class Directory(
    val title: String,
    val server: DlnaServer? = null,
    val id: String = "0",
    val servers: List<DlnaServer> = emptyList(),
    val items: List<DlnaItem> = emptyList(),
    val next: Int? = null,
    val selected: Int = 0,
    val serverEmpty: Boolean = false,
    val filters: BrowserFilters = BrowserFilters()
)

internal sealed interface NetworkAction {
    data object OpenSmb : NetworkAction
    data class Browse(val description: String? = null) : NetworkAction
    data class Play(val url: String, val title: String, val dlna: DlnaHints? = null) : NetworkAction
}

class NetworkLibrary(app: Application) : AndroidViewModel(app) {
    // Keep only data, never an Activity closure, across a permission-dialog rotation.
    internal var pending by mutableStateOf<NetworkAction?>(null)
    private val client = DlnaClient(DIGraph.okHttpClient)
    private val trail = mutableListOf<Directory>()
    private var work: Job? = null
    internal var page by mutableStateOf<Directory?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private fun load(initial: Directory, stage: String, fetch: suspend () -> Directory) {
        work?.cancel()
        page = initial
        busy = true
        error = null
        work = viewModelScope.launch {
            try {
                page = fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Exception) {
                val detail = (failure as? DlnaFailure)?.detail ?: Diagnostics.network(failure)
                error = "Couldn’t reach the server. Check your network and sharing settings." +
                    (detail?.let { "\n$stage · $it" } ?: "")
            } finally {
                if (coroutineContext[Job]?.isCancelled != true) busy = false
            }
        }
    }

    // Tests supply a per-library discovery function so opening Network never probes the real LAN.
    internal var discoverServers: suspend () -> List<DlnaServer> = {
        val wifi = getApplication<Application>().getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("CMediaPlayer:discovery")
        try {
            lock?.acquire()
            client.discover()
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
    }

    fun search(location: String? = null) {
        // Guard repeated taps even before Compose has redrawn the disabled button.
        if (location == null && busy) return
        trail.clear()
        val root = Directory("Media servers")
        load(root, if (location != null) "DLNA description" else "DLNA discovery") {
            root.copy(servers = if (location != null) listOf(client.describe(location)) else discoverServers())
        }
    }

    fun enter(server: DlnaServer, index: Int, folder: DlnaItem? = null) {
        page?.let { trail.add(it.copy(selected = index)) }
        browse(Directory(folder?.title ?: server.title, server, folder?.id ?: "0"))
    }

    internal fun browse(folder: Directory) {
        val server = folder.server ?: return
        load(folder, "DLNA browse") {
            val result = client.browse(server, folder.id, folder.next ?: 0)
            val items = folder.items + result.items
            val selected = folder.items.size.coerceAtMost((items.size - 1).coerceAtLeast(0))
            folder.copy(items = items, next = result.nextOffset, selected = selected,
                serverEmpty = result.serverEmpty)
        }
    }

    fun select(index: Int) { page = page?.copy(selected = index) }

    fun back() {
        pending = null
        work?.cancel()
        busy = false
        error = null
        page = trail.removeLastOrNull()
    }
}

internal fun isLocalHost(host: String): Boolean {
    val name = host.lowercase().removeSurrounding("[", "]").removeSuffix(".")
    if (':' in name) return name == "::1" || name.startsWith("fc") ||
        name.startsWith("fd") || name.startsWith("fe80:")
    return '.' !in name || name.endsWith(".local") || name.endsWith(".lan") ||
        name.endsWith(".home.arpa") || name.startsWith("169.254.") ||
        name.startsWith("127.") || DlnaWire.privateIp(name)
}

internal fun streamAddress(text: String): String? {
    val clean = text.trim()
    if (clean.length > 8192 || !clean.matches(Regex("https?://[^/\\s].*", RegexOption.IGNORE_CASE)) ||
        clean.any { it < ' ' || it == '\\' }) return null
    val url = clean.toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.toString()
}
