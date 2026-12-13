package com.cattailsw.mediaplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cattailsw.mediaplayer.ui.theme.*

@Composable
internal fun SmbScreen(browser: SmbBrowser, play: (Playback) -> Unit) {
    BackHandler(onBack = browser::back)
    val tv = isTelevision()
    val page = browser.page
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(if (tv) 32.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 820.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(browser::back, Modifier.focusRing()) { Text("Back") }
            val path = page?.path
            Text(if (path == null) "SMB share" else path.share + path.folder.replace('\\', '/')
                .let { if (it.isEmpty()) "" else "/$it" },
                Modifier.weight(1f).padding(horizontal = 8.dp), style = Typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (page != null) TextButton(browser::disconnect, Modifier.focusRing()) { Text("Disconnect") }
        }
        if (browser.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        browser.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp)) }
        if (page == null) {
            Login(browser, tv)
        } else key(page.path) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = page.selected)
            val target = remember { FocusRequester() }
            var focus by remember(page, browser.busy) { mutableStateOf(tv) }
            LaunchedEffect(page, browser.busy) {
                if (tv && !browser.busy && page.rows.isNotEmpty()) list.scrollToItem(page.selected)
            }
            LazyColumn(Modifier.weight(1f).widthIn(max = 820.dp).fillMaxWidth(), state = list,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(page.rows.size) { index ->
                    val row = page.rows[index]
                    val mod = if (index == page.selected) Modifier.focusRequester(target) else Modifier
                    TvRow(row.name, if (row.folder) "Folder" else "Play media",
                        if (row.folder) Glyph.Folder else Glyph.Play, { browser.select(index, play) }, mod)
                    if (focus && index == page.selected && !browser.busy) TvFocus(target) { focus = false }
                }
                item {
                    if (page.rows.isEmpty()) Text("No folders or supported media here.", color = Mist)
                    TextButton(browser::refresh, Modifier.then(if (page.rows.isEmpty()) Modifier.focusRequester(target) else Modifier).focusRing(),
                        enabled = !browser.busy) { Text("Refresh") }
                    if (focus && page.rows.isEmpty() && !browser.busy) TvFocus(target) { focus = false }
                }
            }
        }
    }
}

@Composable
private fun Login(browser: SmbBrowser, tv: Boolean) {
    // Deliberately unsaved. A successful login removes these fields from composition.
    var address by remember { mutableStateOf("") }
    var guest by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    val password = remember { TextFieldState() }
    val path = SmbLocation.parse(address.trim())
    val valid = path != null && (guest || user.trim().substringAfter('\\').isNotBlank())
    val first = remember { FocusRequester() }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Open a shared folder on your NAS or PC. Use SMB 2 or 3 on a trusted network.", color = Mist)
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().focusRequester(first),
            enabled = !browser.busy, singleLine = true, label = { Text("Share path") },
            placeholder = { Text("smb://nas/video") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(guest, { guest = it; password.clearText() }, Modifier.focusRing(), enabled = !browser.busy)
            Text("Connect as guest")
        }
        if (!guest) {
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), enabled = !browser.busy,
                singleLine = true, label = { Text("Username") }, placeholder = { Text("User or DOMAIN\\user") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            OutlinedSecureTextField(password, Modifier.fillMaxWidth(), enabled = !browser.busy,
                label = { Text("Password") }, textObfuscationMode = TextObfuscationMode.Hidden)
        }
        Text("Read-only access. Sign-in details stay in memory until you disconnect.", color = Mist,
            style = Typography.bodyMedium)
        Button({
            if (path != null) {
                browser.connect(path, if (guest) null else user.trim(), CharArray(password.text.length) { password.text[it] })
                password.clearText()
            }
        }, Modifier.fillMaxWidth().focusRing(), enabled = valid && !browser.busy) {
            Text(if (browser.busy) "Connecting…" else "Connect")
        }
    }
    if (tv && !browser.busy) TvFocus(first)
}
