package com.cattailsw.mediaplayer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp

internal fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

@Composable
internal fun SpeedDialog(speed: Float, onSelect: (Float) -> Unit, onDismiss: () -> Unit) {
    val rates = listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)
    val focus = remember { FocusRequester() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Playback speed") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            rates.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { rate ->
                        val selected = speed == rate
                        val initial = selected || (speed !in rates && rate == 1f)
                        FilterChip(selected, { onSelect(rate) },
                            label = { Text(speedLabel(rate), maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).focusRing()
                                .then(if (initial) Modifier.focusRequester(focus) else Modifier))
                    }
                }
            }
        }
        if (isTelevision()) TvFocus(focus)
    }, confirmButton = { TextButton(onDismiss, Modifier.focusRing()) { Text("Close") } })
}
