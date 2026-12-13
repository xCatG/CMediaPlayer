package com.cattailsw.mediaplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.app.MediaRouteChooserDialogFragment
import com.cattailsw.mediaplayer.ui.theme.*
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
internal fun CastRemote(sender: CastSender, state: CastPlayback, title: String) {
    val slider = remember { SliderState(0f, trackRange = 0f..1f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(state.position, state.duration, dragging) {
        if (!dragging && state.duration > 0) slider.value = (state.position.toFloat() / state.duration).coerceIn(0f, 1f)
    }
    val ready = state.connected && !state.busy
    val seekable = ready && state.duration > 0
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Symbol(Glyph.Cast, Mint, Modifier.size(46.dp))
            Text(when {
                !state.connected -> "Reconnecting to " + state.device
                state.busy -> "Loading on " + state.device
                else -> "Casting to " + state.device
            }, color = Mint, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (state.duration > 0) {
                Column {
                    Slider(state = slider, onValueChange = { dragging = true; slider.value = it },
                        onValueChangeFinished = {
                            sender.seek((slider.value * state.duration).toLong())
                            dragging = false
                        }, enabled = seekable, modifier = Modifier.semantics { contentDescription = "Seek on TV" })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(if (dragging) (slider.value * state.duration).toLong() else state.position), color = Mist)
                        Text(clock(state.duration), color = Mist)
                    }
                }
            } else if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ sender.seek(state.position - 10_000) }, enabled = seekable) { Text("−10 s") }
                Button(sender::toggle, enabled = ready) { Text(if (state.playing) "Pause" else "Play") }
                TextButton({ sender.seek(state.position + 10_000) }, enabled = seekable) { Text("+10 s") }
            }
            OutlinedButton(sender::disconnect) { Text("Stop casting") }
        }
    }
}
