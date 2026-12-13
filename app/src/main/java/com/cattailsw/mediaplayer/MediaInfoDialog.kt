package com.cattailsw.mediaplayer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.cattailsw.mediaplayer.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun MediaInfoDialog(player: ExoPlayer, probe: MediaProbe, dismiss: () -> Unit) {
    // Only sample while visible. Adaptive playback and track selection can change the format.
    val sections by produceState(initialValue = remember(player) { probe.snapshot(player) }, player) {
        while (true) {
            delay(750)
            value = probe.snapshot(player)
        }
    }
    InfoDialog("Media info", sections, dismiss)
}

@Composable
internal fun InfoDialog(title: String, sections: List<InfoSection>, dismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Panel, shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.padding(16.dp).widthIn(max = 500.dp).fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    val step = when (event.key) {
                        Key.DirectionDown -> 1
                        Key.DirectionUp -> -1
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        scope.launch {
                            scroll.animateScrollTo((scroll.value + step * scroll.viewportSize / 2)
                                .coerceIn(0, scroll.maxValue))
                        }
                    }
                    true
                }) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Symbol(Glyph.Info, Mint, Modifier.size(22.dp))
                    Text(title, Modifier.weight(1f).padding(start = 10.dp),
                        style = MaterialTheme.typography.titleLarge, color = Paper)
                    TextButton(dismiss, Modifier.focusRequester(close).focusRing()) { Text("Close") }
                }
                HorizontalDivider(color = Mist.copy(alpha = .2f))
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 14.dp)) {
                    sections.forEachIndexed { index, section ->
                        if (index > 0) {
                            Spacer(Modifier.height(14.dp))
                            Text(section.heading, color = Mint, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                        }
                        for ((label, value) in section.rows) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(label, Modifier.weight(.39f), style = MaterialTheme.typography.bodyMedium,
                                    color = Mist)
                                Text(value, Modifier.weight(.61f), style = MaterialTheme.typography.bodyMedium,
                                    color = Paper, textAlign = TextAlign.End)
                            }
                        }
                    }
                }
            }
        }
        if (isTelevision()) TvFocus(close)
    }
}
