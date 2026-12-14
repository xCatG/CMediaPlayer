package com.cattailsw.mediaplayer

import android.view.LayoutInflater
import android.view.View
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.VideoSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.common.util.Size
import com.cattailsw.mediaplayer.ui.theme.*

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ExoPlayerScreen(
    playback: ExoHolderVM, title: String, picture: Picture, lastCrt: CrtMode, onChange: (Picture) -> Unit,
    editing: Boolean, onEdit: (Boolean) -> Unit, onExit: () -> Unit
) {
    val current = playback.player ?: return
    fun readNotice() = codecNotice(current.currentTracks, current.trackSelectionParameters.disabledTrackTypes)
    var notice by remember(current) { mutableStateOf(readNotice()) }
    // The AndroidView and these callbacks live for the item, including player retries
    // and TV route switches. Recreating the native view steals focus from the CRT switch.
    var controls by remember { mutableStateOf(true) }
    var view by remember { mutableStateOf<GesturePlayerView?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var speed by remember(current) { mutableFloatStateOf(current.playbackParameters.speed) }
    var infoOpen by remember(current) { mutableStateOf(false) }
    val infoFocus = remember { FocusRequester() }
    var restoreInfoFocus by remember { mutableStateOf(false) }
    var speedMenu by remember(current) { mutableStateOf(false) }
    var canChangeSpeed by remember(current) { mutableStateOf(false) }
    var videoSize by remember(current) { mutableStateOf(current.videoSize) }
    val options = remember { FocusRequester() }
    var focusOptions by remember { mutableStateOf(false) }
    val tv = isTelevision()
    var toolbarFocused by remember { mutableStateOf(false) }
    var toolbarHeight by remember { mutableIntStateOf(0) }
    val item = playback.media
    val canCast = remember(item, tv) {
        castEligible(item, tv)
    }
    var chooseCast by remember(item) { mutableStateOf(false) }
    DisposableEffect(current) {
        val listener = object : Player.Listener {
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                speed = playbackParameters.speed
            }
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                canChangeSpeed = availableCommands.contains(Player.COMMAND_SET_SPEED_AND_PITCH)
            }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onEvents(player: Player, events: Player.Events) {
                // Keep the last confirmed missing track if a separate stream error stops playback.
                if (player.playerError == null && events.containsAny(
                        Player.EVENT_TRACKS_CHANGED, Player.EVENT_TRACK_SELECTION_PARAMETERS_CHANGED)) {
                    notice = readNotice()
                }
            }
        }
        listener.onAvailableCommandsChanged(current.availableCommands)
        current.addListener(listener)
        onDispose { current.removeListener(listener) }
    }
    LaunchedEffect(editing, current, view, playback.problem) {
        view?.let {
            if (editing || playback.problem != null) {
                it.hideController()
                focusOptions = false
                restoreInfoFocus = false
            } else if (tv) {
                it.showController()
                if (!toolbarFocused) it.focusTransport()
            }
        }
    }
    LaunchedEffect(restoreInfoFocus, controls) {
        if (restoreInfoFocus && controls && !editing && playback.problem == null) {
            infoFocus.requestFocus()
            restoreInfoFocus = false
        }
    }
    LaunchedEffect(focusOptions, controls, playback.problem) {
        if (focusOptions && controls && !editing && playback.problem == null) {
            options.requestFocus()
            focusOptions = false
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val bannerTop = if (controls && !editing) with(LocalDensity.current) { toolbarHeight.toDp() } else 12.dp
        val side = maxWidth > maxHeight && maxWidth >= 540.dp
        val paneWidth = if (side && editing) minOf(maxWidth * .46f, 360.dp) else 0.dp
        val paneHeight = if (!side && editing) maxHeight * .56f else 0.dp
        Box(Modifier.fillMaxSize().padding(end = paneWidth, bottom = paneHeight),
            contentAlignment = Alignment.Center) {
            val ratio = if (playback.hdrOutput) null else picture.shape.ratio
            val raster = playback.raster
            var viewSize by remember { mutableStateOf(Size.ZERO) }
            LaunchedEffect(current, viewSize) {
                playback.viewport(viewSize.width, viewSize.height)
            }
            AndroidView(
                factory = { context ->
                    (LayoutInflater.from(context).inflate(R.layout.fragment_exo_player, FrameLayout(context), false) as GesturePlayerView).apply {
                        view = this
                        onFeedback = { feedback = it }
                        onZoom = { zoom = it }
                        onOptions = { focusOptions = true }
                        setEnableComposeSurfaceSyncWorkaround(true)
                        setShowPreviousButton(false)
                        setShowNextButton(false)
                        setShowSubtitleButton(true)
                        styleTransport()
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        if (tv) setControllerAnimationEnabled(false)
                        controllerShowTimeoutMs = 3000
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                            controls = it == View.VISIBLE
                            if (!controls && tv && !this.editing && playback.problem == null) requestFocus()
                        })
                    }
                },
                modifier = (if (ratio == null) Modifier.fillMaxSize() else Modifier.aspectRatio(ratio))
                    .onSizeChanged {
                        viewSize = Size(it.width, it.height)
                    },
                onRelease = { it.bind(null) },
                update = { view ->
                    // Media3's idle timer cannot see focus in the separate Compose toolbar.
                    val timeout = if (tv && toolbarFocused) 0 else 3000
                    if (view.controllerShowTimeoutMs != timeout) view.controllerShowTimeoutMs = timeout
                    view.editing = editing
                    view.bind(current)
                    view.aspect = ratio ?: when {
                        raster.height > 0 -> raster.width.toFloat() / raster.height
                        videoSize.height > 0 -> videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                        else -> 0f
                    }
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
            if (playback.problem == null && !editing && feedback == null && playback.benchmark.message == null) {
                notice?.let { CodecBanner(it, controls, bannerTop) }
            }
            feedback?.let {
                Text(it, Modifier.background(Ink.copy(alpha = .88f), MaterialTheme.shapes.medium)
                    .padding(horizontal = 18.dp, vertical = 10.dp), color = Mint,
                    style = MaterialTheme.typography.titleLarge)
            }
            val problem = playback.problem
            if (problem != null) {
                Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text("Unable to play this media", color = ErrorRed, style = MaterialTheme.typography.titleMedium)
                    Text(problem, color = Mist, style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center)
                    notice?.takeIf { it.message != problem }?.let {
                        Text(it.message, Modifier.padding(top = 8.dp), color = Paper,
                            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    val retry = remember { FocusRequester() }
                    Row {
                        TextButton(onExit, Modifier.focusRing()) { Text("Back") }
                        TextButton({
                            playback.media?.let { playback.open(it, picture, direct = playback.directOnly) }
                        }, Modifier.focusRequester(retry).focusRing()) { Text("Try again") }
                        Diagnostics.DetailsButton(playback.problemDetails)
                    }
                    if (canCast) CastButton { chooseCast = true }
                    if (tv) TvFocus(retry)
                }
            } else if ((controls || speedMenu || infoOpen) && !editing) {
                val stack = !tv && this@BoxWithConstraints.maxHeight > 400.dp &&
                    (this@BoxWithConstraints.maxWidth < (if (canCast || zoom > 1f) 440.dp else 370.dp) ||
                        LocalDensity.current.fontScale > 1.25f)
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .onSizeChanged { toolbarHeight = it.height }
                    .onFocusChanged { toolbarFocused = it.hasFocus }.focusGroup()
                    .background(
                    Brush.verticalGradient(listOf(Color(0xE5000000), Color(0x99000000), Color.Transparent))
                ).padding(horizontal = if (tv) 32.dp else 10.dp, vertical = if (tv) 20.dp else 8.dp)) {
                    val actions = @Composable {
                        if (zoom > 1f) TextButton({ view?.resetZoom() },
                            Modifier.semantics { contentDescription = "Reset zoom" }) { Text("Fit") }
                        if (canCast) CastButton { chooseCast = true }
                        IconButton({ infoOpen = true }, Modifier.focusRequester(infoFocus).focusRing()
                            .semantics { contentDescription = "Media info" }) {
                            Symbol(Glyph.Info, Paper, Modifier.size(24.dp))
                        }
                        OutlinedButton({ speedMenu = true },
                            Modifier.focusRequester(options).focusRing()
                                .semantics { contentDescription = "Playback speed" },
                            enabled = canChangeSpeed, contentPadding = PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = Mint),
                            border = BorderStroke(1.dp, Outline.copy(.55f))) {
                            Text(speedLabel(speed), fontSize = 16.sp, maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton({ onEdit(true) }, Modifier.focusRing(),
                            contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Symbol(Glyph.Adjust, Mint, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Picture", maxLines = 1)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onExit, Modifier.focusRing().semantics { contentDescription = "Back" }) {
                            Symbol(Glyph.Back, Paper, Modifier.size(24.dp))
                        }
                        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (tv && !playback.directOnly && !playback.hdrOutput) {
                            FilledTonalButton({
                                if (canSwitchVideoRoute(current.isCurrentMediaItemSeekable,
                                        current.isCurrentMediaItemLive, current.isCurrentMediaItemDynamic)) {
                                    onChange(picture.copy(mode = if (picture.filtered) CrtMode.ORIGINAL else lastCrt))
                                } else onEdit(true)
                            }, Modifier.focusRing(),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (picture.filtered) SelectedRow else Panel,
                                    contentColor = if (picture.filtered) Mint else Mist)) {
                                Text(if (picture.filtered) "CRT on · ${picture.mode.title}" else "CRT off")
                            }
                        }
                        if (!stack) actions()
                    }
                    if (stack) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) { actions() }
                }
            }
        }
        playback.benchmark.message?.takeIf { !editing && !infoOpen && playback.problem == null }?.let {
            Text(it, Modifier.align(Alignment.TopCenter).padding(top = bannerTop)
                .background(Ink.copy(alpha = .87f), MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp, vertical = 7.dp), color = Mint,
                style = MaterialTheme.typography.labelLarge)
        }
        val castError = playback.cast.error
        if (castError != null) {
            val closeError = { chooseCast = false; playback.cast.error = null }
            AlertDialog(onDismissRequest = closeError, title = { Text("Cast") }, text = { Text(castError) },
                confirmButton = { TextButton(closeError) { Text("OK") } })
        } else if (canCast && chooseCast && item != null) {
            CastDialog(playback.cast, item) { chooseCast = false }
        }
        if (infoOpen && playback.problem == null) {
            playback.probe?.let { probe ->
                MediaInfoDialog(current, probe, playback) {
                    infoOpen = false
                    view?.showController()
                    restoreInfoFocus = tv
                }
            }
        }
        if (speedMenu && playback.problem == null) {
            SpeedDialog(speed, onSelect = { rate ->
                if (current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                    current.setPlaybackSpeed(rate)
                    view?.showController()
                }
                speedMenu = false
            }, onDismiss = { speedMenu = false })
        }
        if (editing) {
            PicturePanel(picture, lastCrt, onChange, playback.directOnly, playback.hdrOutput, onDone = { onEdit(false) },
                pendingRoute = playback.pendingRoute, restart = playback::restartForPicture,
                modifier = if (side) Modifier.align(Alignment.CenterEnd).width(paneWidth).fillMaxHeight()
                    else Modifier.align(Alignment.BottomCenter).height(paneHeight).fillMaxWidth())
        }
    }
}

@Composable
private fun BoxScope.CodecBanner(notice: CodecNotice, controls: Boolean, bannerTop: Dp) {
    // A video with unsupported sound should remain watchable. Show the explanation
    // again with the controls. With no picture, keep the message on the empty screen.
    var firstShow by remember(notice) { mutableStateOf(true) }
    LaunchedEffect(notice) {
        if (!notice.noPicture) {
            kotlinx.coroutines.delay(6_000)
            firstShow = false
        }
    }
    if (!notice.noPicture && !firstShow && !controls) return
    val centered = notice.noPicture && !controls
    Column(Modifier.align(if (centered) Alignment.Center else Alignment.TopCenter)
        .padding(horizontal = 16.dp).padding(top = bannerTop, bottom = 12.dp)
        .widthIn(max = 440.dp)
        .background(Ink.copy(alpha = .94f), MaterialTheme.shapes.medium)
        .padding(horizontal = 18.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(notice.title, color = Amber, style = MaterialTheme.typography.titleMedium)
        Text(notice.message, color = Paper,
            style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
            textAlign = TextAlign.Center)
    }
}
