package com.cattailsw.mediaplayer

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.cattailsw.mediaplayer.ui.theme.*
import kotlinx.coroutines.flow.first

@Composable
internal fun isTelevision() = LocalConfiguration.current.uiMode and
    Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

@Composable
internal fun Modifier.focusRing(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .border(3.dp, if (focused) Mint else Color.Transparent, MaterialTheme.shapes.medium)
}

// ActivityScenario and on-screen keyboards can leave a TV in touch mode. In that
// mode Compose buttons reject focus until the first key and that key is lost.
@Composable
internal fun TvFocus(requester: FocusRequester, onFocused: () -> Unit = {}) {
    val input = LocalInputModeManager.current
    LaunchedEffect(requester) {
        if (input.inputMode != InputMode.Keyboard) {
            input.requestInputMode(InputMode.Keyboard)
            snapshotFlow { input.inputMode }.first { it == InputMode.Keyboard }
        }
        if (requester.requestFocus()) onFocused()
    }
}

private enum class NetworkDialog { Denied, Server, Stream }

@Composable
internal fun LibraryNavigation(
    library: NetworkLibrary, play: (NetworkAction.Play) -> Unit,
    smb: SmbBrowser, playSmb: (Playback) -> Unit,
    home: @Composable (openNetwork: () -> Unit, openUrl: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    var onNetwork by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<NetworkDialog?>(null) }
    fun perform(action: NetworkAction) {
        when (action) {
            NetworkAction.OpenSmb -> smb.start()
            is NetworkAction.Browse -> library.search(action.description)
            is NetworkAction.Play -> play(action)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = library.pending ?: return@rememberLauncherForActivityResult
        library.pending = null
        if (granted) perform(request) else dialog = NetworkDialog.Denied
    }
    fun network(action: NetworkAction) {
        if (library.pending != null) return
        if (Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            library.pending = action
            permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else perform(action)
    }

    val page = library.page
    when {
        smb.active -> SmbScreen(smb, playSmb)
        page?.server != null -> {
            BackHandler { library.back() }
            DirectoryScreen(page, library) { url, title, hints -> network(NetworkAction.Play(url, title, hints)) }
        }
        onNetwork || page != null -> {
            val back = {
                library.back()
                onNetwork = false
            }
            BackHandler(onBack = back)
            NetworkHub(page, library.busy || library.pending != null, library.error, back,
                addFolder = { network(NetworkAction.OpenSmb) },
                discover = { network(NetworkAction.Browse()) },
                manual = { dialog = NetworkDialog.Server },
                enter = { server, index -> library.enter(server, index) })
        }
        // Only a fresh Home → Network action starts discovery. Back and rotation reuse the results.
        else -> home({
            onNetwork = true
            network(NetworkAction.Browse())
        }, { dialog = NetworkDialog.Stream })
    }

    when (dialog) {
        NetworkDialog.Denied -> AlertDialog(onDismissRequest = { dialog = null },
            title = { Text("Local network access") },
            text = { Text("Allow local network access in app settings to connect to devices on this network.") },
            confirmButton = { TextButton({ dialog = null }, Modifier.focusRing()) { Text("OK") } },
            containerColor = Panel)
        NetworkDialog.Server, NetworkDialog.Stream -> AddressDialog(
            server = dialog == NetworkDialog.Server, onClose = { dialog = null }
        ) { url ->
            val server = dialog == NetworkDialog.Server
            dialog = null
            val host = url.toUri().host.orEmpty()
            if (server) network(NetworkAction.Browse(url))
            else if (isLocalHost(host)) network(NetworkAction.Play(url, host))
            else play(NetworkAction.Play(url, host))
        }
        null -> Unit
    }
}

@Composable
internal fun NetworkHeading(
    title: String, back: () -> Unit, modifier: Modifier = Modifier,
    backModifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(back, backModifier.focusRing(), contentPadding = PaddingValues(horizontal = 10.dp)) {
            Symbol(Glyph.Back, Mint, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Back")
        }
        Text(title, Modifier.weight(1f), style = Typography.titleLarge, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
private fun NetworkHub(
    page: Directory?, busy: Boolean, error: String?, back: () -> Unit, addFolder: () -> Unit,
    discover: () -> Unit, manual: () -> Unit, enter: (DlnaServer, Int) -> Unit
) {
    val tv = isTelevision()
    val servers = page?.servers.orEmpty()
    val selected = page?.selected ?: 0
    val search = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    val list = rememberLazyListState()
    var restoreFocus by remember(selected, servers, busy) { mutableStateOf(tv && !busy) }
    val targetVisible by remember(list, selected) {
        derivedStateOf { list.layoutInfo.visibleItemsInfo.any { it.index == selected + 1 } }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(top = 8.dp)) {
            NetworkHeading("Network", back)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Shared folders", style = Typography.titleMedium)
                        MediaRow("Add folder", Glyph.Folder, addFolder,
                            detail = "SMB share on a NAS or PC")
                        Spacer(Modifier.height(4.dp))
                        Text("Media servers", style = Typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(discover, Modifier.weight(1f).focusRequester(search).focusRing(),
                                enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text(if (busy) "Scanning…" else "Rescan")
                            }
                            OutlinedButton(manual, Modifier.weight(1f).focusRing(),
                                contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text("Add server")
                            }
                        }
                        when {
                            busy -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text("Looking for DLNA servers…", color = Mist, style = Typography.bodyMedium)
                            }
                            error != null -> NetworkStatus(error, isError = true)
                            page != null && servers.isEmpty() -> NetworkStatus(
                                "No media servers found. Enable DLNA on your PC or NAS and connect to the same network.")
                            page == null -> Text("Allow local network access to find DLNA servers.",
                                color = Mist, style = Typography.bodyMedium)
                        }
                    }
                }
                items(servers.size) { index ->
                    val server = servers[index]
                    val rowModifier = if (index == selected) Modifier.focusRequester(target) else Modifier
                    MediaRow(server.title, Glyph.Network, { enter(server, index) }, rowModifier,
                        detail = "DLNA media server", selected = index == selected, enabled = !busy)
                    if (restoreFocus && index == selected && targetVisible) TvFocus(target) { restoreFocus = false }
                }
            }
        }
    }
    if (!busy && servers.isNotEmpty() && (tv || selected > 0)) {
        LaunchedEffect(selected, servers) {
            if (!targetVisible) list.scrollToItem(selected + 1)
        }
    }
    if (tv && !busy && servers.isEmpty()) TvFocus(search)
}

@Composable
internal fun NetworkStatus(message: String, isError: Boolean = false) {
    val accent = if (isError) ErrorRed else Amber
    Surface(color = Panel, shape = Shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Symbol(Glyph.Info, accent, Modifier.size(20.dp))
            Text(message, Modifier.weight(1f), color = Paper, style = Typography.bodyMedium)
        }
    }
}

@Composable
private fun AddressDialog(server: Boolean, onClose: () -> Unit, submit: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val url = streamAddress(input)
    val valid = url != null && (!server || runCatching { DlnaWire.endpoint(url) }.isSuccess)
    AlertDialog(onDismissRequest = onClose, title = { Text(if (server) "Add DLNA server" else "Open URL") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (server) "Enter the HTTP or HTTPS device description XML address using the server’s private IP."
                    else "Enter a direct video, audio or HLS address.", color = Mist)
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().focusRequester(first).focusRing(),
                    singleLine = true, label = { Text(if (server) "Description URL" else "Stream URL") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = input.isNotBlank() && !valid)
            }
            if (isTelevision()) TvFocus(first)
        },
        confirmButton = {
            TextButton({ url?.let(submit) }, Modifier.focusRing(), enabled = valid) {
                Text(if (server) "Connect" else "Play")
            }
        },
        dismissButton = { TextButton(onClose, Modifier.focusRing()) { Text("Cancel") } },
        containerColor = Panel)
}

@Composable
private fun DirectoryScreen(page: Directory, library: NetworkLibrary, play: (String, String, DlnaHints) -> Unit) {
    val server = checkNotNull(page.server)
    val error = library.error
    val message = error ?: when {
        page.items.isNotEmpty() -> null
        page.serverEmpty -> "The server reports this folder is empty. Check its indexed folders and sharing settings."
        else -> "No playable media on this page."
    }
    val reload = when {
        error != null -> "Retry"
        page.next != null -> "Load more"
        page.serverEmpty -> "Refresh"
        else -> null
    }
    val rows = remember(page.items) {
        page.items.map { BrowserEntry(it.title, it.url == null) }
    }
    key(server, page.id) {
        MediaBrowser(page.title, "DLNA", rows, page.selected, library.busy, message, error != null,
            reload, { library.browse(page) }, library::back, filters = page.filters,
            hasMore = page.next != null) { index ->
            val item = page.items[index]
            val url = item.url
            if (url == null) library.enter(server, index, item)
            else {
                library.select(index)
                play(url, item.title, item.hints)
            }
        }
    }
}
