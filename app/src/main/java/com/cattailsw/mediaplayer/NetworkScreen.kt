package com.cattailsw.mediaplayer

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import kotlinx.coroutines.flow.first
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cattailsw.mediaplayer.ui.theme.*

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

@Composable
internal fun TvHome(picture: Picture, demo: () -> Unit, preview: () -> Unit,
                    servers: () -> Unit, url: () -> Unit, share: () -> Unit) {
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().padding(horizontal = 52.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 1060.dp).verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(42.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Symbol(Glyph.Logo, Mint, Modifier.size(40.dp))
                    Text("CMediaPlayer", style = Typography.headlineMedium)
                }
                DemoCard(Modifier.fillMaxWidth().focusRing(), demo)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Watch on TV", style = Typography.headlineMedium)
                TvRow("Media servers", "Browse DLNA on your network", Glyph.Folder, servers,
                    Modifier.focusRequester(first))
                TvRow("Open URL", "Play an HTTP, HTTPS or HLS stream", Glyph.Play, url)
                TvRow("Picture mode", picture.mode.title, Glyph.Adjust, preview)
                TvRow("SMB share", "Open a shared folder on a NAS or PC", Glyph.Folder, share)
            }
        }
    }
    TvFocus(first)
}

@Composable
internal fun TvRow(title: String, detail: String, icon: Glyph, action: () -> Unit,
                  modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().focusRing().clip(MaterialTheme.shapes.medium)
        .background(Panel).clickable(role = Role.Button, onClick = action)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Symbol(icon, Mint, Modifier.size(23.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = Typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Mist, style = Typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Symbol(Glyph.Next, Mist, Modifier.size(18.dp))
    }
}

@Composable
internal fun LibraryNavigation(library: NetworkLibrary, play: (NetworkAction.Play) -> Unit,
                      smb: SmbBrowser, playSmb: (Playback) -> Unit,
                      home: @Composable (() -> Unit, () -> Unit, () -> Unit) -> Unit) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    fun perform(action: NetworkAction) {
        when (action) {
            NetworkAction.OpenSmb -> smb.start()
            is NetworkAction.Browse -> library.search(action.description)
            is NetworkAction.Play -> play(action)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = library.pending
        library.pending = null
        if (granted) request?.let(::perform) else dialog = "denied"
    }
    fun network(action: NetworkAction) {
        if (Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            library.pending = action
            permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else perform(action)
    }
    val page = library.page
    val search = { network(NetworkAction.Browse()) }
    if (smb.active) {
        SmbScreen(smb, playSmb)
    } else if (page == null) {
        home(search, { dialog = "stream" }, { network(NetworkAction.OpenSmb) })
    } else {
        BackHandler { library.back() }
        DirectoryScreen(page, library, search, { dialog = "server" }) { url, title, hints ->
            network(NetworkAction.Play(url, title, hints))
        }
    }
    when (dialog) {
        "denied" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Local network access") },
            text = { Text("Allow local network access in app settings to browse and play from a media server.") },
            confirmButton = { TextButton({ dialog = null }) { Text("OK") } })
        "server", "stream" -> AddressDialog(dialog == "server", onClose = { dialog = null }) { url ->
            val server = dialog == "server"
            dialog = null
            val host = url.toUri().host.orEmpty()
            if (server) network(NetworkAction.Browse(url))
            else if (isLocalHost(host)) network(NetworkAction.Play(url, host))
            else play(NetworkAction.Play(url, host))
        }
    }
}

@Composable
private fun AddressDialog(server: Boolean, onClose: () -> Unit, submit: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val url = streamAddress(input)
    val valid = url != null && (!server || runCatching { DlnaWire.endpoint(url) }.isSuccess)
    AlertDialog(onDismissRequest = onClose, title = { Text(if (server) "Add DLNA server" else "Open URL") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (server) "Enter the HTTP or HTTPS device description XML address using the server’s private IP."
                    else "Enter a direct video, audio or HLS address.", color = Mist)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("URL") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = input.isNotBlank() && !valid)
            }
        },
        confirmButton = {
            TextButton({ url?.let(submit) }, enabled = valid) { Text(if (server) "Connect" else "Play") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

@Composable
private fun DirectoryScreen(page: Directory, library: NetworkLibrary, discover: () -> Unit,
                            manual: () -> Unit, play: (String, String, DlnaHints) -> Unit) {
    val server = page.server
    val tv = isTelevision()
    val count = if (server == null) page.servers.size else page.items.size
    val button = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(if (tv) 38.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 820.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(library::back, Modifier.focusRing()) { Text("Back") }
            Text(page.title, Modifier.weight(1f).padding(horizontal = 10.dp), style = Typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (server == null) TextButton(manual, Modifier.focusRequester(button).focusRing()) { Text("Add server") }
        }
        Spacer(Modifier.height(12.dp))
        if (library.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        key(server, page.id) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = page.selected)
            var restoreFocus by remember(page.selected, count, library.busy) { mutableStateOf(true) }
            LazyColumn(Modifier.weight(1f).widthIn(max = 820.dp).fillMaxWidth(),
                state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(count) { index ->
                    val mod = if (index == page.selected) Modifier.focusRequester(target) else Modifier
                    if (server == null) {
                        val device = page.servers[index]
                        TvRow(device.title, "DLNA media server", Glyph.Folder, { library.enter(device, index) }, mod)
                    } else {
                        val row = page.items[index]
                        val folder = row.url == null
                        TvRow(row.title, if (folder) "Folder" else "Play media",
                            if (folder) Glyph.Folder else Glyph.Play, {
                                if (row.url == null) library.enter(server, index, row)
                                else { library.select(index); play(row.url, row.title, row.hints) }
                            }, mod)
                    }
                    if (tv && restoreFocus && index == page.selected && !library.busy) {
                        // A lazy row can receive focus only after it has entered composition.
                        TvFocus(target) { restoreFocus = false }
                    }
                }
                item {
                    if (!library.busy) {
                        val message = library.error ?: when {
                            count > 0 -> ""
                            server == null -> "No servers found. Enable DLNA on your PC or NAS and connect to the same network."
                            page.serverEmpty -> "The server reports this folder is empty. Check its indexed folders and sharing settings."
                            else -> "No playable media on this page."
                        }
                        Column(Modifier.padding(10.dp)) {
                            if (message.isNotEmpty()) Text(message, color = Mist)
                            if (server == null) TextButton(discover, Modifier.focusRing()) { Text("Search again") }
                            else if (library.error != null || page.next != null || page.serverEmpty) {
                                val action = when {
                                    library.error != null -> "Retry"
                                    page.next != null -> "Load more"
                                    else -> "Refresh"
                                }
                                TextButton({ library.browse(page) }, Modifier.focusRequester(button).focusRing()) {
                                    Text(action)
                                }
                                if (tv && count == 0) TvFocus(button)
                            }
                        }
                    }
                }
            }
            if (tv && !library.busy) {
                if (page.selected in 0 until count) {
                    LaunchedEffect(page.selected) { list.scrollToItem(page.selected) }
                } else if (server == null) TvFocus(button)
            }
        }
    }
}
