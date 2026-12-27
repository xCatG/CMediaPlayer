package com.cattailsw.mediaplayer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.cattailsw.mediaplayer.ui.theme.SelectedRow
import com.cattailsw.mediaplayer.ui.theme.Ink
import com.cattailsw.mediaplayer.ui.theme.Mint
import com.cattailsw.mediaplayer.ui.theme.Mist
import com.cattailsw.mediaplayer.ui.theme.Panel
import com.cattailsw.mediaplayer.ui.theme.Paper
import kotlin.math.roundToInt

@Composable
internal fun PicturePanel(picture: Picture, lastCrt: CrtMode, change: (Picture) -> Unit, directOnly: Boolean, hdrOutput: Boolean,
                 onDone: () -> Unit, modifier: Modifier, pendingRoute: VideoRoute?, restart: () -> Unit) {
    val done = remember { FocusRequester() }
    val toggle = remember { FocusRequester() }
    val tv = isTelevision()
    if (tv) TvFocus(done)
    Column(modifier.clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
        .background(Ink).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Picture", style = MaterialTheme.typography.titleLarge)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text("Mode · ${picture.mode.title}", Modifier.background(SelectedRow, MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 5.dp), color = Mint,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onDone, Modifier.focusRequester(done).focusRing()) { Text("Done") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (!hdrOutput) Row(Modifier.fillMaxWidth().selectableGroup().clip(MaterialTheme.shapes.small).background(Panel)) {
                FrameShape.entries.forEach { shape ->
                    val selected = shape == picture.shape
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(3.dp).focusRing().padding(3.dp).clip(MaterialTheme.shapes.small)
                        .background(if (selected) Mint else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) { change(picture.copy(shape = shape)) },
                        contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selected) Symbol(Glyph.Done, Ink, Modifier.size(16.dp).padding(end = 2.dp))
                            Text(shape.title, color = if (selected) Ink else Paper,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (hdrOutput) {
                Text("HDR output uses the original picture. CRT modes are available for SDR.", color = Mist)
                if (tv && picture.filtered) {
                    TextButton({
                        done.requestFocus()
                        change(picture.copy(mode = CrtMode.ORIGINAL))
                    }, Modifier.focusRing()) { Text("Turn CRT off") }
                }
                if (pendingRoute == VideoRoute.DIRECT) RestartStream(pendingRoute, done, restart)
            } else if (directOnly) {
                Text("Video effects unavailable. Playing the original picture.", color = Mist)
            } else {
                if (tv) {
                    Row(Modifier.fillMaxWidth().focusRequester(toggle).focusRing()
                        .toggleable(picture.filtered, role = Role.Switch) { enabled ->
                            change(picture.copy(mode = if (enabled) lastCrt else CrtMode.ORIGINAL))
                        }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("CRT", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(if (picture.filtered) "On" else "Off", Modifier.padding(end = 12.dp), color = Mist)
                        Switch(checked = picture.filtered, onCheckedChange = null)
                    }
                    if (pendingRoute != null) RestartStream(pendingRoute, toggle, restart)
                    Spacer(Modifier.height(8.dp))
                }
                Text("Picture mode", Modifier.padding(bottom = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = Mist)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CrtMode.entries.forEach { mode ->
                        if (tv && mode == CrtMode.ORIGINAL) return@forEach
                        val selected = mode == picture.mode
                        Row(Modifier.fillMaxWidth().focusRing().clip(MaterialTheme.shapes.medium)
                            .background(if (selected) SelectedRow else Panel)
                            .then(if (selected) Modifier.border(1.dp, Mint.copy(.62f), MaterialTheme.shapes.medium)
                                else Modifier)
                            .selectable(selected, role = Role.RadioButton) { change(picture.copy(mode = mode)) }
                            .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            MaskSample(mode)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(mode.title, style = MaterialTheme.typography.titleMedium,
                                    color = if (selected) Mint else Paper)
                                Text(mode.summary, style = MaterialTheme.typography.bodySmall, color = Mist)
                            }
                            if (selected) Symbol(Glyph.Done, Mint, Modifier.size(20.dp))
                        }
                        if (selected && !tv && mode != CrtMode.ORIGINAL) {
                            Column(Modifier.fillMaxWidth().background(Panel, MaterialTheme.shapes.medium)
                                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Adjustment("Strength", picture.strength) { change(picture.copy(strength = it)) }
                                if (mode.flat) Adjustment("Corner falloff", picture.corners, falloff = true) {
                                    change(picture.copy(corners = it))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RestartStream(target: VideoRoute, returnFocus: FocusRequester, restart: () -> Unit) {
    Text(if (target == VideoRoute.DIRECT)
        "CRT is off. Restart to bypass graphics processing. Your current position will be lost."
    else "Restart to use CRT on this stream. Your current position will be lost.", color = Mist)
    TextButton({
        returnFocus.requestFocus()
        restart()
    }, Modifier.focusRing()) { Text("Restart stream") }
}

@Composable
private fun Adjustment(label: String, value: Int, falloff: Boolean = false, commit: (Int) -> Unit) {
    val state = remember(value) { SliderState(value.toFloat(), trackRange = 0f..100f) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text(if (falloff) "${(state.value / 2).roundToInt() / 10f}%" else "${state.value.roundToInt()}%",
            color = Mint, style = MaterialTheme.typography.labelMedium)
    }
    Slider(state = state, onValueChange = { state.value = it },
        modifier = Modifier.focusRing().semantics { contentDescription = label },
        onValueChangeFinished = { commit(state.value.roundToInt()) })
}

@Composable
private fun MaskSample(mode: CrtMode) {
    if (mode == CrtMode.ORIGINAL) {
        Symbol(Glyph.Logo, Mint, Modifier.size(34.dp))
        return
    }
    val columns = when (mode) {
        CrtMode.FD, CrtMode.LIVING_ROOM -> 9
        CrtMode.G200, CrtMode.ARCADE -> 12
        CrtMode.T966, CrtMode.STUDIO -> 15
        CrtMode.FW900 -> 18
        else -> 6
    }
    val colors = listOf(Color(0xFFFF8998), Mint, Color(0xFF84AAFF))
    Canvas(Modifier.size(34.dp, 26.dp).clip(MaterialTheme.shapes.extraSmall).background(Panel)) {
        val pitch = size.width / columns
        for (i in 0 until columns) {
            val x = pitch * (i + .5f)
            drawLine(colors[i % 3], Offset(x, 0f), Offset(x, size.height), pitch * .64f)
        }
        val rows = if (mode.flat) 2 else 6
        for (i in 0 until rows) {
            val y = size.height * (i + .5f) / rows
            drawLine(Ink.copy(alpha = if (mode.flat) .4f else .9f), Offset(0f, y), Offset(size.width, y),
                if (mode.flat) .7.dp.toPx() else 1.5.dp.toPx())
        }
    }
}
