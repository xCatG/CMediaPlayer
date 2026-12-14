package com.cattailsw.mediaplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cattailsw.mediaplayer.ui.theme.*

@Composable
internal fun SmbScreen(browser: SmbBrowser, play: (Playback) -> Unit) {
    BackHandler(onBack = browser::back)
    val page = browser.page
    if (page == null) {
        SmbLogin(browser)
    } else key(page.path) {
        val rows = remember(page.rows) { page.rows.map { BrowserEntry(it.name, it.folder) } }
        val title = page.path.folder.substringAfterLast('\\').ifEmpty { page.path.share }
        val error = browser.error
        val message = error ?: if (rows.isEmpty()) "No folders or supported media here." else null
        MediaBrowser(title, "SMB", rows, page.selected, browser.busy, message, error != null,
            "Refresh", browser::refresh, browser::back, disconnect = browser::disconnect,
            filters = page.filters) { index ->
            browser.select(index, play)
        }
    }
}

@Composable
private fun SmbLogin(browser: SmbBrowser) {
    // Deliberately unsaved. A successful login removes these fields from composition.
    var address by remember { mutableStateOf("") }
    var guest by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    val password = remember { TextFieldState() }
    val path = SmbLocation.parse(address.trim())
    val valid = path != null && (guest || user.trim().substringAfter('\\').isNotBlank())
    val tv = isTelevision()
    val first = remember { FocusRequester() }

    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(top = 8.dp)) {
            NetworkHeading("Add folder", browser::back)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Open an SMB 2 or 3 shared folder on your NAS or PC.", color = Mist)
                if (browser.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                browser.error?.let { NetworkStatus(it, isError = true) }
                OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().focusRequester(first).focusRing(),
                    enabled = !browser.busy, singleLine = true, label = { Text("Share path") },
                    placeholder = { Text("smb://host/share") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing().toggleable(
                    value = guest, enabled = !browser.busy, role = Role.Checkbox,
                    onValueChange = { guest = it; password.clearText() }
                ), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(guest, onCheckedChange = null, enabled = !browser.busy)
                    Text("Connect as guest")
                }
                if (!guest) {
                    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().focusRing(), enabled = !browser.busy,
                        singleLine = true, label = { Text("Username") },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                    OutlinedSecureTextField(password, Modifier.fillMaxWidth().focusRing(), enabled = !browser.busy,
                        label = { Text("Password") }, textObfuscationMode = TextObfuscationMode.Hidden)
                }
                Text("Read-only access. Sign-in details stay in memory until you disconnect.", color = Mist,
                    style = Typography.bodyMedium)
                Button({
                    if (path != null) {
                        browser.connect(path, if (guest) null else user.trim(),
                            CharArray(password.text.length) { password.text[it] })
                        password.clearText()
                    }
                }, Modifier.fillMaxWidth().focusRing(), enabled = valid && !browser.busy) {
                    Text(if (browser.busy) "Connecting…" else "Connect")
                }
            }
        }
    }
    if (tv && !browser.busy) TvFocus(first)
}
