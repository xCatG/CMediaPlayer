package com.cattailsw.mediaplayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.datasource.DataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SmbPage(
    val path: SmbLocation, val rows: List<SmbEntry>, val selected: Int = 0,
    val filters: BrowserFilters = BrowserFilters()
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SmbBrowser(app: Application) : AndroidViewModel(app) {
    private val networks = app.getSystemService(ConnectivityManager::class.java)
    private val monitor = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            if (access?.network == network) disconnect()
        }
    }
    var active by mutableStateOf(false)
        private set
    var page by mutableStateOf<SmbPage?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private val trail = ArrayDeque<SmbPage>()
    private var access: SmbAccess? = null
    private var job: Job? = null
    private var link: SmbLink? = null

    fun start() { active = true }

    fun connect(path: SmbLocation, user: String?, password: CharArray) {
        if (!active || busy || page != null) {
            password.fill('\u0000')
            return
        }
        val network = networks.activeNetwork
        if (network == null) {
            password.fill('\u0000')
            error = "Connect to your local network first."
            return
        }
        access = SmbAccess(network, path, user, password)
        networks.registerDefaultNetworkCallback(monitor, Handler(Looper.getMainLooper()))
        load(path)
    }

    fun select(index: Int, play: (Playback) -> Unit) {
        if (busy) return
        val current = page ?: return
        val login = access ?: return
        val row = current.rows[index]
        val child = current.path.child(row.name) ?: return
        page = current.copy(selected = index)
        if (row.folder) load(child)
        else play(Playback("cmedia://smb/file".toUri(), row.name, external = false, demo = false,
            source = DataSource.Factory { SmbDataSource(login, child.folder) }))
    }

    fun refresh() { page?.let { if (!busy) load(it.path) } }

    private fun load(path: SmbLocation) {
        val request = SmbLink(checkNotNull(access))
        link = request
        busy = true
        error = null
        job = viewModelScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { request.use { it.list(path) } }
                if (link !== request) return@launch
                page?.let { if (it.path != path) trail.addLast(it) }
                page = if (page?.path == path) page?.copy(rows = rows, selected = 0) else SmbPage(path, rows)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (link !== request) return@launch
                val issue = smbFailure(failure)
                error = issue.message.orEmpty() + (issue.detail?.let { "\nSMB · $it" } ?: "")
                if (page == null) forgetLogin()
            } finally {
                if (link === request) {
                    link = null
                    busy = false
                }
            }
        }
    }

    private fun cancelLoad() {
        val pending = link
        link = null
        job?.cancel()
        pending?.abort()
        busy = false
        error = null
    }

    fun back() {
        if (busy) {
            cancelLoad()
            if (page == null) forgetLogin()
        } else if (trail.isNotEmpty()) {
            error = null
            page = trail.removeLast()
        } else disconnect()
    }

    private fun forgetLogin() {
        if (access != null) networks.unregisterNetworkCallback(monitor)
        access?.close()
        access = null
    }

    fun disconnect() {
        cancelLoad()
        forgetLogin()
        trail.clear()
        page = null
        active = false
    }

    override fun onCleared() = disconnect()
}
