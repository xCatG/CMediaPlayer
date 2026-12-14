package com.cattailsw.mediaplayer

import androidx.compose.foundation.BorderStroke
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
internal fun MediaInfoDialog(player: ExoPlayer, probe: MediaProbe, playback: ExoHolderVM, dismiss: () -> Unit) {
    // Only sample while visible. Adaptive playback and track selection can change the format.
    val sections by produceState(initialValue = remember(player) { probe.snapshot(player) }, player) {
        while (true) {
            delay(750)
            value = probe.snapshot(player)
        }
    }
    val benchmark = playback.benchmark
    val shown = benchmark.latest?.let { sections.take(1) + it + sections.drop(1) } ?: sections
    val video = player.videoFormat != null
    InfoDialog("Media info", shown, action = {
        if (video || benchmark.running) {
            TextButton({
                if (benchmark.running) benchmark.cancel() else playback.startBenchmark()
                dismiss()
            }, Modifier.focusRing(), enabled = benchmark.running || playback.playing) {
                Text(if (benchmark.running) "Stop" else "Benchmark")
            }
        }
    }, dismiss = dismiss)
}

@Composable
internal fun InfoDialog(title: String, sections: List<InfoSection>,
                        action: (@Composable () -> Unit)? = null, dismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Panel, shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, Outline.copy(alpha = .4f)),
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
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Symbol(Glyph.Info, Mint, Modifier.size(22.dp))
                    Text(title, Modifier.weight(1f).padding(start = 8.dp),
                        style = MaterialTheme.typography.titleMedium, color = Paper)
                    action?.invoke()
                    TextButton(dismiss, Modifier.focusRequester(close).focusRing()) { Text("Close") }
                }
                HorizontalDivider(color = Mist.copy(alpha = .2f))
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 14.dp)) {
                    sections.forEachIndexed { index, section ->
                        if (index > 0) {
                            HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Mist.copy(alpha = .18f))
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
