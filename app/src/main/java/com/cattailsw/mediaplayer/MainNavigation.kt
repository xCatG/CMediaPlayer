package com.cattailsw.mediaplayer

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    BackHandler(enabled = item != null) {
        if (remote != null) playback.cast.disconnect()
        else if (editing) editing = false else onExit()
    }
    Surface(color = if (item == null) Ink else Color.Black, contentColor = Paper, modifier = Modifier.fillMaxSize()) {
        if (item == null) {
            LibraryNavigation(library, onStream, smb, onSmb) { servers, url, share ->
                val preview = { editing = true; onDemo() }
                if (isTelevision()) TvHome(picture, onDemo, preview, servers, url, share)
                else Home(picture, onOpen, onDemo, preview, servers, url, share)
            }
        } else if (remote != null) {
            CastRemote(playback.cast, remote, name ?: item.title)
        } else {
            // A decoder retry replaces the player. Reconnect the surface and all view callbacks.
            key(playback.player) {
                ExoPlayerScreen(playback, name ?: item.title, picture, lastCrt, onChange, editing,
                    onEdit = { editing = it }, onExit = { editing = false; onExit() })
            }
        }
    }
}

@Composable
private fun Home(picture: Picture, onOpen: () -> Unit, onDemo: () -> Unit, onPreview: () -> Unit,
                 servers: () -> Unit, url: () -> Unit, share: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 680.dp && maxWidth > maxHeight
        val gap = if (wide) 36.dp else 24.dp
        Column(Modifier.widthIn(max = if (wide) 1000.dp else 500.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Symbol(Glyph.Logo, Mint, Modifier.size(40.dp))
                Text("CMediaPlayer", style = Typography.headlineMedium)
            }
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    DemoCard(Modifier.weight(1.3f), onDemo)
                    Actions(Modifier.weight(1f), picture, onOpen, onPreview, servers, url, share)
                }
            } else {
                DemoCard(Modifier.fillMaxWidth(), onDemo)
                Actions(Modifier.fillMaxWidth(), picture, onOpen, onPreview, servers, url, share)
            }
        }
    }
}

@Composable
internal fun DemoCard(modifier: Modifier, onDemo: () -> Unit) {
    Box(modifier.aspectRatio(4f / 3).clip(Shapes.large)
        .clickable(role = Role.Button, onClickLabel = "Play demo", onClick = onDemo)) {
        Image(painterResource(R.drawable.night_train), null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0.44f to Color.Transparent, 1f to Color(0xE5060913))))
        Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).background(Paper, CircleShape), contentAlignment = Alignment.Center) {
                Symbol(Glyph.Play, Ink, Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Night train", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("DEMO  /  0:12", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 1.3.sp, color = Mint)
            }
        }
    }
}

@Composable
private fun Actions(modifier: Modifier, picture: Picture, onOpen: () -> Unit, onPreview: () -> Unit,
                    servers: () -> Unit, url: () -> Unit, share: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onOpen, Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = Shapes.medium) {
            Symbol(Glyph.Folder, Ink, Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text("Open media", style = Typography.titleMedium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(servers, Modifier.weight(1.35f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(8.dp), shape = Shapes.medium) { Text("Media servers") }
            FilledTonalButton(url, Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(8.dp), shape = Shapes.medium) { Text("Open URL") }
        }
        FilledTonalButton(share, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = Shapes.medium) {
            Text("SMB share")
        }
        Surface(onClick = onPreview, shape = Shapes.medium, color = Panel) {
            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Symbol(Glyph.Adjust, Mint, Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text("Picture mode", style = Typography.bodyMedium, color = Mist)
                    Text(picture.mode.title, style = Typography.titleMedium)
                }
                Symbol(Glyph.Next, Mist, Modifier.size(20.dp))
            }
        }
        Text("Double-tap the sides to skip 10 seconds. Drag to seek, or pinch to zoom and pan.",
            style = Typography.bodyMedium, color = Mist)
    }
}
