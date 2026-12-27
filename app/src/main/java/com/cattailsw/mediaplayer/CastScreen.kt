package com.cattailsw.mediaplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.app.MediaRouteChooserDialogFragment
import com.cattailsw.mediaplayer.ui.theme.*
import com.cattailsw.mediaplayer.ui.theme.Typography
import com.cattailsw.mediaplayer.ui.theme.Shapes
import java.util.Locale

@Composable
internal fun CastButton(onClick: () -> Unit) {
    IconButton(onClick, Modifier.semantics { contentDescription = "Cast" }) {
        Symbol(Glyph.Cast, Paper, Modifier.size(24.dp))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun CastDialog(sender: CastSender, item: Playback, dismiss: () -> Unit) {
    val activity = LocalActivity.current as? FragmentActivity ?: return
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) sender.initialize()
        else sender.error = "Allow local network access to find TVs on your network."
    }
    LaunchedEffect(item) {
        if (Build.VERSION.SDK_INT >= 37 && activity.checkSelfPermission(
                Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else sender.initialize()
    }
    val destination = sender.destination
    val context = sender.context
    val name = destination?.castDevice?.friendlyName ?: "TV"
    AlertDialog(onDismissRequest = dismiss, title = { Text("Cast to TV") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                sender.connecting || context == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                destination != null -> {
                    Text(name, color = Mint, style = MaterialTheme.typography.titleMedium)
                    Text("The TV will receive the full stream link, including any access token, and fetch the media directly.")
                }
                else -> Text("Choose a device on the same network. The TV needs access to this stream.")
            }
            Text(if (castConnectEnabled) "CRT modes use CMediaPlayer on the TV. Other receivers use standard playback."
                else "This build uses Google’s standard receiver. CRT effects stay on this device.",
                style = MaterialTheme.typography.bodySmall, color = Mist)
        }
    }, confirmButton = {
        if (destination == null) {
            TextButton(enabled = context != null && !sender.connecting, onClick = {
                val fragments = activity.supportFragmentManager
                if (context != null && !fragments.isStateSaved && fragments.findFragmentByTag("cast-picker") == null) {
                    val selector = context.mergedSelector
                    if (selector == null) sender.error = "No Cast routes are available."
                    else MediaRouteChooserDialogFragment().apply { routeSelector = selector }
                        .show(fragments, "cast-picker")
                }
            }) { Text("Choose device") }
        } else {
            TextButton(onClick = { dismiss(); sender.send(destination, item) },
                enabled = !sender.connecting) { Text("Send to TV") }
        }
    }, dismissButton = {
        if (destination != null) TextButton({ sender.disconnect(); dismiss() }) { Text("Disconnect") }
        else TextButton(dismiss) { Text("Cancel") }
    })
}

private fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds < 3600) String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun CastRemote(sender: CastSender, state: CastPlayback, title: String, source: String) {
    RemoteControls(state, title, source, sender::seek, sender::toggle, sender::disconnect)
}

@Composable
internal fun RemoteControls(state: CastPlayback, title: String, source: String, seek: (Long) -> Unit,
                            toggle: () -> Unit, disconnect: () -> Unit) {
    val ready = state.connected && !state.busy
    val seekable = ready && state.duration > 0
    var drag by remember(state.device, seekable, state.duration) { mutableStateOf<Float?>(null) }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Symbol(Glyph.Cast, Mint, Modifier.size(28.dp))
                Text(state.device, Modifier.weight(1f), style = Typography.titleLarge, color = Paper,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // Remote streams have no local poster. Keep the active receiver and title readable.
            Box(Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(SelectedRow, Panel)), Shapes.large).padding(24.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(when {
                        !state.connected -> "Reconnecting to TV"
                        state.busy -> "Loading on TV"
                        state.playing -> "Playing on TV"
                        else -> "Paused on TV"
                    }, color = if (state.connected) Mint else Amber, style = Typography.labelLarge)
                    Text(source, color = Mist, style = Typography.labelMedium)
                    Text(title, color = Paper, style = Typography.titleLarge, maxLines = 4,
                        overflow = TextOverflow.Ellipsis)
                    if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (state.duration > 0) {
                val fraction = drag ?: (state.position.toFloat() / state.duration).coerceIn(0f, 1f)
                Column {
                    Slider(value = fraction, onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let { seek((it * state.duration).toLong()) }
                            drag = null
                        }, enabled = seekable, modifier = Modifier.semantics { contentDescription = "Seek on TV" },
                        colors = SliderDefaults.colors(inactiveTrackColor = Slate))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(drag?.let { (it * state.duration).toLong() } ?: state.position), color = Paper)
                        Text(clock(state.duration), color = Mist)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RemoteSkip(false, seekable) { seek(state.position - 10_000) }
                FilledIconButton(onClick = toggle, enabled = ready, modifier = Modifier.size(68.dp)
                    .semantics { contentDescription = if (state.playing) "Pause on TV" else "Play on TV" }) {
                    Symbol(if (state.playing) Glyph.Pause else Glyph.Play, LocalContentColor.current, Modifier.size(32.dp))
                }
                RemoteSkip(true, seekable) { seek(state.position + 10_000) }
            }
            OutlinedButton(disconnect, Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                border = BorderStroke(1.dp, ErrorRed.copy(.5f))) {
                Symbol(Glyph.Cast, ErrorRed, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Stop casting")
            }
        }
    }
}

@Composable
private fun RemoteSkip(forward: Boolean, enabled: Boolean, skip: () -> Unit) {
    FilledTonalButton(skip, enabled = enabled, contentPadding = PaddingValues(4.dp), shape = CircleShape,
        modifier = Modifier.size(60.dp).semantics {
            contentDescription = if (forward) "Skip forward 10 seconds" else "Skip back 10 seconds"
        }) { Text(if (forward) "+10 s" else "−10 s", style = Typography.labelLarge) }
}
