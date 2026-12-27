package com.cattailsw.mediaplayer

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong

/** Native transport buttons and the time bar handle their own taps. The background handles gestures. */
@androidx.annotation.OptIn(UnstableApi::class)
class GesturePlayerView(context: Context, attrs: AttributeSet?) : PlayerView(context, attrs) {
    var onFeedback: (String?) -> Unit = {}
    var onZoom: (Float) -> Unit = {}
    var onOptions: () -> Unit = {}
    var editing = false
        set(value) {
            if (value != field) controllerAutoShow = !value
            field = value
        }
    var aspect = 0f
        set(value) {
            if (field != value) {
                field = value
                clampZoom()
            }
        }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val doubleSlop = ViewConfiguration.get(context).scaledDoubleTapSlop
    private var zoom = VideoZoom()
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var span = 0f
    private var startPosition = 0L
    private var preview: Long? = null
    private var moved = false
    private var multi = false
    private var tapX = 0f
    private var tapY = 0f
    private var pending = false
    private var secondTap = false
    private val singleTap = Runnable {
        pending = false
        if (isAttachedToWindow && player != null) performClick()
    }
    private val dismiss = Runnable { onFeedback(null) }

    fun bind(next: Player?) {
        if (player === next) return
        cancelGesture()
        resetZoom()
        player = next
    }

    override fun onDetachedFromWindow() {
        cancelGesture()
        super.onDetachedFromWindow()
    }

    private fun cancelGesture() {
        removeCallbacks(singleTap)
        removeCallbacks(dismiss)
        pending = false
        secondTap = false
        preview = null
        multi = false
        moved = false
        onFeedback(null)
    }

    private fun feedback(message: String, hold: Boolean = false) {
        removeCallbacks(dismiss)
        onFeedback(message)
        if (!hold) postDelayed(dismiss, 800)
    }

    private fun canSeek(p: Player) = p.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        && p.isCurrentMediaItemSeekable && !p.isPlayingAd

    private fun skip(forward: Boolean) {
        val p = player ?: return
        if (!canSeek(p)) {
            feedback("Seeking unavailable")
            return
        }
        if (forward) p.seekForward() else p.seekBack()
        feedback(if (forward) "+10 s" else "−10 s")
    }

    private fun applyZoom(next: VideoZoom) {
        zoom = next
        // Transform only the video plane. Controls, progress and captions stay in place.
        videoSurfaceView?.apply {
            scaleX = next.scale
            scaleY = next.scale
            translationX = next.x
            translationY = next.y
        }
        onZoom(next.scale)
    }

    fun resetZoom() = applyZoom(VideoZoom())

    private fun clampZoom() {
        if (zoom.scale > 1f) applyZoom(zoom.transform(1f, 0f, 0f, 0f, 0f, width, height, aspect))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampZoom()
    }

    private fun pinch(e: MotionEvent, begin: Boolean) {
        val x = (e.getX(0) + e.getX(1)) / 2
        val y = (e.getY(0) + e.getY(1)) / 2
        val distance = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
        if (!begin && span > slop && distance > 0 && aspect > 0f) {
            applyZoom(zoom.transform(distance / span, lastX, lastY, x - lastX, y - lastY,
                width, height, aspect))
            feedback(String.format(Locale.ROOT, "%.2f×", zoom.scale))
        }
        span = distance
        lastX = x
        lastY = y
    }

    private fun beginPinch(e: MotionEvent) {
        cancelGesture()
        multi = true
        pinch(e, true)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && aspect > 0f) {
            // The child that received DOWN gets CANCEL, so a two-finger gesture can't click it.
            beginPinch(event)
            return true
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun performClick(): Boolean {
        if (editing) return false
        return super.performClick()
    }

    fun focusTransport() {
        val play = findViewById<android.view.View>(androidx.media3.ui.R.id.exo_play_pause)
        if (play?.requestFocus() != true) requestFocus()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val p = player ?: return false
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                controllerAutoShow = !editing
                secondTap = pending && hypot(x - tapX, y - tapY) <= doubleSlop
                removeCallbacks(singleTap)
                pending = false
                moved = false
                multi = false
                preview = null
                startX = x
                startY = y
                lastX = x
                lastY = y
                startPosition = p.currentPosition
            }
            MotionEvent.ACTION_POINTER_DOWN -> beginPinch(event)
            MotionEvent.ACTION_POINTER_UP -> {
                // Rebase the remaining pair on the next move, never seek on final lift.
                span = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                if (multi) {
                    if (event.pointerCount == 2) pinch(event, false)
                    return true
                }
                val delta = x - startX
                val vertical = y - startY
                if (!moved && hypot(delta, vertical) <= slop) return true
                if (!moved && zoom.scale == 1f && abs(delta) > abs(vertical)
                    && canSeek(p) && p.duration > 0) preview = startPosition
                moved = true
                if (zoom.scale > 1f) {
                    applyZoom(zoom.transform(1f, lastX, lastY, x - lastX, y - lastY, width, height, aspect))
                } else if (preview != null && p.duration > 0 && width > 0) {
                    // A full-width swipe moves at most two minutes. Only release seeks the decoder.
                    val step = (minOf(120_000L, p.duration) * delta / width).roundToLong()
                    val target = (startPosition + step).coerceIn(0, p.duration)
                    preview = target
                    feedback("${elapsed(target)}  /  ${elapsed(p.duration)}", hold = true)
                }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                val target = preview
                when {
                    multi -> Unit
                    target != null -> {
                        if (canSeek(p) && p.duration > 0) p.seekTo(target.coerceIn(0, p.duration))
                        postDelayed(dismiss, 400)
                    }
                    moved -> Unit
                    secondTap && x < width * .4f -> skip(false)
                    secondTap && x > width * .6f -> skip(true)
                    secondTap -> performClick()
                    else -> {
                        tapX = x
                        tapY = y
                        pending = true
                        postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout().toLong())
                    }
                }
                preview = null
            }
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    private fun elapsed(ms: Long) = android.text.format.DateUtils.formatElapsedTime(ms / 1000)

    // Let the player's native buttons and timeline take over when visible.
    private var handledKey = KeyEvent.KEYCODE_UNKNOWN

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == handledKey) {
            handledKey = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && !editing) controllerAutoShow = true
        if (!editing && !isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    handledKey = event.keyCode
                    // Media3 normally reopens controls on BUFFERING → READY while paused.
                    // Keep a sequence of remote seeks in skip mode until the next non-seek key.
                    if (player?.playWhenReady == false) controllerAutoShow = false
                    skip(event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    handledKey = event.keyCode
                    showController()
                    focusTransport()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    handledKey = event.keyCode
                    showController()
                    onOptions()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                    handledKey = event.keyCode
                    player?.let { p ->
                        onCenterKey(object : ReplayTarget {
                            override val ended get() = p.playbackState == Player.STATE_ENDED
                            override val playWhenReady get() = p.playWhenReady
                            override fun seekToDefaultPosition() = p.seekToDefaultPosition()
                            override fun play() = p.play()
                            override fun pause() = p.pause()
                        }, event.repeatCount)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

/** Minimal player surface needed for a single center / Enter / Space press. */
internal interface ReplayTarget {
    val ended: Boolean
    val playWhenReady: Boolean
    fun seekToDefaultPosition()
    fun play()
    fun pause()
}

/**
 * One press restarts an ended non-looping video instead of pausing it.
 * Repeats are ignored so holding the key does not toggle playback repeatedly.
 */
internal fun onCenterKey(target: ReplayTarget, repeatCount: Int): Boolean {
    if (repeatCount != 0) return false
    // Capture ended before seeking: a synchronous seek can move STATE_ENDED to
    // STATE_BUFFERING before the play/pause decision is evaluated.
    val replay = target.ended
    when {
        replay -> {
            target.seekToDefaultPosition()
            target.play()
        }
        target.playWhenReady -> target.pause()
        else -> target.play()
    }
    return true
}
