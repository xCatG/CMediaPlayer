package com.cattailsw.mediaplayer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cattailsw.mediaplayer.ui.theme.*
import com.cattailsw.mediaplayer.ui.theme.Shapes
import com.cattailsw.mediaplayer.ui.theme.Typography

internal fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

@Composable
internal fun SpeedDialog(speed: Float, onSelect: (Float) -> Unit, onDismiss: () -> Unit) {
    val rates = listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)
    val focus = remember { FocusRequester() }
    val tv = isTelevision()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Panel, shape = Shapes.medium, border = BorderStroke(1.dp, Outline.copy(.4f)),
            modifier = Modifier.padding(16.dp).widthIn(max = 400.dp).fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Playback speed", Modifier.weight(1f), style = Typography.titleLarge)
                    IconButton(onDismiss, Modifier.focusRing()) {
                        Symbol(Glyph.Close, Mist, Modifier.size(22.dp)
                            .semantics { contentDescription = "Close playback speed" })
                    }
                }
                Spacer(Modifier.height(10.dp))
                BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    val minimum = with(LocalDensity.current) { 50.sp.toDp() } + 34.dp
                    val columns = ((maxWidth + 8.dp) / (minimum + 8.dp)).toInt().coerceIn(1, 3)
                    Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rates.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { rate ->
                                    val selected = speed == rate
                                    val initial = selected || (speed !in rates && rate == 1f)
                                    Surface(selected = selected, onClick = { onSelect(rate) },
                                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                                            .then(if (initial) Modifier.focusRequester(focus) else Modifier)
                                            .focusRing().then(if (tv) Modifier.padding(4.dp) else Modifier),
                                        shape = Shapes.small, color = if (selected) Mint else Ink,
                                        contentColor = if (selected) Ink else Paper,
                                        border = if (selected) null else BorderStroke(1.dp, Outline)) {
                                        Row(Modifier.padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center) {
                                            if (selected) {
                                                Symbol(Glyph.Done, Ink, Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Text(speedLabel(rate), style = Typography.titleMedium.copy(
                                                fontSize = 16.sp, fontFeatureSettings = "tnum"))
                                        }
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                TextButton(onDismiss, Modifier.align(Alignment.End).padding(top = 6.dp).focusRing()) {
                    Text("Close")
                }
            }
        }
        if (tv) TvFocus(focus)
    }
}
