package com.cattailsw.mediaplayer

import android.view.LayoutInflater
import android.view.View
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.common.util.Size
import com.cattailsw.mediaplayer.ui.theme.Mint
import com.cattailsw.mediaplayer.ui.theme.Mist
import com.cattailsw.mediaplayer.ui.theme.Paper

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ExoPlayerScreen(
    playback: ExoHolderVM, title: String, picture: Picture, onChange: (Picture) -> Unit,
    editing: Boolean, onEdit: (Boolean) -> Unit, onExit: () -> Unit
) {
    val current = playback.player ?: return
    var controls by remember { mutableStateOf(true) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val side = maxWidth > maxHeight && maxWidth >= 540.dp
        val paneWidth = if (side && editing) minOf(maxWidth * .46f, 360.dp) else 0.dp
        val paneHeight = if (!side && editing) maxHeight * .56f else 0.dp
        Box(Modifier.fillMaxSize().padding(end = paneWidth, bottom = paneHeight),
            contentAlignment = Alignment.Center) {
            val ratio = picture.shape.ratio
            val raster = playback.raster
            var viewSize by remember { mutableStateOf(Size.ZERO) }
            LaunchedEffect(current, viewSize) {
                playback.viewport(viewSize.width, viewSize.height)
            }
            AndroidView(
                factory = { context ->
                    (LayoutInflater.from(context).inflate(R.layout.fragment_exo_player, FrameLayout(context), false) as PlayerView).apply {
                        setEnableComposeSurfaceSyncWorkaround(true)
                        setShowPreviousButton(false)
                        setShowNextButton(false)
                        setShowSubtitleButton(true)
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        controllerShowTimeoutMs = 3000
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                            controls = it == View.VISIBLE
                        })
                    }
                },
                modifier = (if (ratio == null) Modifier.fillMaxSize() else Modifier.aspectRatio(ratio))
                    .onSizeChanged {
                        viewSize = Size(it.width, it.height)
                    },
                onRelease = { it.player = null },
                update = { view ->
                    view.player = current
                    view.resizeMode = if (ratio == null) AspectRatioFrameLayout.RESIZE_MODE_FIT
                        else AspectRatioFrameLayout.RESIZE_MODE_FILL
                    // Media3 fits into the *buffer* even in FILL mode. Give it a buffer at
                    // source aspect, then let the compositor stretch it into the chosen frame.
                    val holder = (view.videoSurfaceView as SurfaceView).holder
                    if (ratio != null && raster.width > 0 && viewSize.width > 0) {
                        val scale = minOf(viewSize.width.toFloat() / raster.width,
                            viewSize.height.toFloat() / raster.height)
                        holder.setFixedSize((raster.width * scale).toInt().coerceAtLeast(1),
                            (raster.height * scale).toInt().coerceAtLeast(1))
                    } else {
                        holder.setSizeFromLayout()
                    }
                }
            )
            val problem = playback.problem
            if (problem != null) {
                Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text("Unable to play this media", style = MaterialTheme.typography.titleMedium)
                    Text(when (problem) {
                        "IO NO PERMISSION" -> "Open this file from a picker that grants read access."
                        "IO FILE NOT FOUND" -> "The file could not be found."
                        "IO NETWORK CONNECTION FAILED" -> "Check your connection and try again."
                        else -> problem
                    }, color = Mist, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onExit) { Text("Back") }
                        TextButton({
                            playback.media?.let { playback.open(it, picture, direct = playback.directOnly) }
                        }) { Text("Try again") }
                    }
                }
            } else if (controls && !editing) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(
                    Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent))
                ).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onExit, Modifier.semantics { contentDescription = "Back" }) {
                        Symbol(Glyph.Back, Paper, Modifier.size(24.dp))
                    }
                    Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton({ onEdit(true) }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Symbol(Glyph.Adjust, Mint, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Picture")
                    }
                }
            }
        }
        if (editing) {
            PicturePanel(picture, onChange, playback.directOnly, playback.hdrOutput, onDone = { onEdit(false) },
                modifier = if (side) Modifier.align(Alignment.CenterEnd).width(paneWidth).fillMaxHeight()
                    else Modifier.align(Alignment.BottomCenter).height(paneHeight).fillMaxWidth())
        }
    }
}
