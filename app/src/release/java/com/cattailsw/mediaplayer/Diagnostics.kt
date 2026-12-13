package com.cattailsw.mediaplayer

import androidx.compose.runtime.Composable
import androidx.media3.common.PlaybackException

// Only the debug source set knows how to collect or present diagnostics.
internal object Diagnostics {
    fun network(error: Throwable? = null, status: Int? = null): String? = null
    fun playback(item: Playback, error: PlaybackException, positionMs: Long): List<InfoSection> = emptyList()
    @Composable fun DetailsButton(sections: List<InfoSection>) = Unit
}
