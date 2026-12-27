package com.cattailsw.mediaplayer

import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cattailsw.mediaplayer.ui.theme.*

@Composable
internal fun MainNavigation(
    smb: SmbBrowser, onSmb: (Playback) -> Unit,
    library: NetworkLibrary, onStream: (NetworkAction.Play) -> Unit,
    playback: ExoHolderVM, picture: Picture, lastCrt: CrtMode, name: String?, onChange: (Picture) -> Unit,
    onOpen: () -> Unit, onDemo: () -> Unit, onExit: () -> Unit
) {
    val item = playback.media
    val remote = playback.cast.remote
    var editing by rememberSaveable(item?.takeIf { it.external }?.uri) { mutableStateOf(false) }
    var onNetwork by rememberSaveable { mutableStateOf(false) }
    var demoExpanded by rememberSaveable { mutableStateOf<Boolean?>(null) }
    BackHandler(enabled = item != null) {
        if (remote != null) playback.cast.disconnect()
        else if (editing) editing = false else onExit()
    }
    Surface(color = if (item == null) Ink else Color.Black, contentColor = Paper, modifier = Modifier.fillMaxSize()) {
        if (item == null) {
            LibraryNavigation(library, onStream, smb, onSmb, onNetwork,
                closeNetwork = { onNetwork = false }) { url ->
                Home(picture, onOpen, { onNetwork = true }, url, onDemo,
                    onPreview = { editing = true; onDemo() }, expanded = demoExpanded,
                    onExpand = { demoExpanded = it })
            }
        } else if (remote != null) {
            CastRemote(playback.cast, remote, name ?: item.title, if (item.dlna != null) "DLNA" else "Stream URL")
        } else {
            // Keep the editor's scroll and D-pad focus when a TV changes the video path.
            key(item) {
                ExoPlayerScreen(playback, name ?: item.title, picture, lastCrt, onChange, editing,
                    onEdit = { editing = it }, onExit = { editing = false; onExit() })
            }
        }
    }
}

@Composable
private fun Home(
    picture: Picture, open: () -> Unit, network: () -> Unit, url: () -> Unit,
    onDemo: () -> Unit, onPreview: () -> Unit, expanded: Boolean?, onExpand: (Boolean) -> Unit
) {
    val tv = isTelevision()
    val first = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        val wide = tv || maxWidth >= 680.dp
        val compactPreview = expanded ?: (maxWidth >= 400.dp && maxHeight >= 720.dp)
        val margin = if (tv) 36.dp else if (wide) 32.dp else 20.dp
        Column(
            Modifier.widthIn(max = if (wide) 1080.dp else 500.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = margin, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(if (wide) 22.dp else 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Symbol(Glyph.Logo, Mint, Modifier.size(40.dp))
                Text("CMediaPlayer", style = Typography.headlineMedium)
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tv) {
                        DemoCard(Modifier.weight(1.3f), onDemo)
                        HomeActions(Modifier.weight(1f), picture, open, network, url, onPreview, first, tv)
                    } else {
                        HomeActions(Modifier.weight(1f), picture, open, network, url, onPreview, first, tv)
                        DemoCard(Modifier.weight(1.3f), onDemo)
                    }
                }
            } else {
                HomeActions(Modifier.fillMaxWidth(), picture, open, network, url, onPreview, first, tv)
                DemoPreview(compactPreview, onExpand, onDemo)
            }
        }
    }
    if (tv) TvFocus(first)
}

@Composable
private fun HomeActions(
    modifier: Modifier, picture: Picture, open: () -> Unit, network: () -> Unit, url: () -> Unit,
    preview: () -> Unit, first: FocusRequester, tv: Boolean
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val primary = if (tv) network else open
        val primaryModifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
        Button(primary, if (tv) primaryModifier.focusRequester(first).focusRing() else primaryModifier) {
            Symbol(if (tv) Glyph.Network else Glyph.Folder, Ink, Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(if (tv) "Network" else "Open media", style = Typography.titleMedium)
        }
        if (tv) {
            HomeSource("Stream URL", Glyph.Link, url, Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeSource("Network", Glyph.Network, network, Modifier.weight(1f))
                HomeSource("Stream URL", Glyph.Link, url, Modifier.weight(1f))
            }
        }
        OutlinedButton(preview, Modifier.fillMaxWidth().heightIn(min = 52.dp).focusRing(),
            shape = Shapes.medium, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            Symbol(Glyph.Adjust, Mint, Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Picture mode", color = Mist, style = Typography.labelMedium)
                Text(picture.mode.title, color = Paper, style = Typography.titleMedium)
            }
            Symbol(Glyph.Next, Mist, Modifier.size(18.dp))
        }
        if (tv) {
            val context = LocalContext.current
            val pickerAvailable = remember(context) {
                ActivityResultContracts.OpenDocument().createIntent(context, arrayOf("video/*", "audio/*"))
                    .resolveActivity(context.packageManager) != null
            }
            if (pickerAvailable) HomeSource("Open media", Glyph.Folder, open, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HomeSource(title: String, icon: Glyph, action: () -> Unit, modifier: Modifier) {
    FilledTonalButton(action, modifier.heightIn(min = 52.dp).focusRing(), shape = Shapes.medium,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
        Symbol(icon, Mint, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DemoPreview(expanded: Boolean, onExpand: (Boolean) -> Unit, onDemo: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (expanded) {
                Text("CRT preview", Modifier.weight(1f), color = Mist, style = Typography.labelLarge)
            } else {
                FilledTonalButton(onDemo, Modifier.weight(1f).heightIn(min = 48.dp).focusRing(),
                    shape = Shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Symbol(Glyph.Play, Mint, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Night train", Modifier.weight(1f), style = Typography.titleMedium)
                }
            }
            val action = if (expanded) "Collapse preview" else "Expand preview"
            IconButton({ onExpand(!expanded) }, Modifier.focusRing().semantics { contentDescription = action }) {
                Symbol(if (expanded) Glyph.ChevronUp else Glyph.ChevronDown, Mist, Modifier.size(24.dp))
            }
        }
        if (expanded) DemoCard(Modifier.fillMaxWidth(), onDemo)
    }
}

@Composable
private fun DemoCard(modifier: Modifier, onDemo: () -> Unit) {
    Box(modifier.aspectRatio(4f / 3).focusRing().clip(Shapes.large)
        .clickable(role = Role.Button, onClickLabel = "Play demo", onClick = onDemo)) {
        Image(painterResource(R.drawable.night_train), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0.4f to Color.Transparent, 1f to Color(0xE5060913))))
        Row(Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).background(Paper, CircleShape), contentAlignment = Alignment.Center) {
                Symbol(Glyph.Play, Ink, Modifier.size(22.dp))
            }
            Column {
                Text("Night train", style = Typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Demo · 0:12", style = Typography.labelMedium, color = Paper)
            }
        }
    }
}
