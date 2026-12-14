package com.cattailsw.mediaplayer

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as MediaUi
import com.cattailsw.mediaplayer.ui.theme.*

/** Keep Media3's native timeline, accessibility, input handling, captions and track menus. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlayerView.styleTransport() {
    val density = resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    findViewById<DefaultTimeBar>(MediaUi.id.exo_progress)?.apply {
        setPlayedColor(Mint.toArgb())
        setScrubberColor(Mint.toArgb())
        setBufferedColor(Outline.toArgb())
        setUnplayedColor(Slate.toArgb())
    }
    findViewById<View>(MediaUi.id.exo_bottom_bar)?.setBackgroundColor(Ink.copy(.94f).toArgb())
    findViewById<TextView>(MediaUi.id.exo_position)?.setTextColor(Paper.toArgb())
    findViewById<TextView>(MediaUi.id.exo_duration)?.setTextColor(Mist.toArgb())
    findViewById<ImageButton>(MediaUi.id.exo_play_pause)?.apply {
        fun disc(focused: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (focused) Mint.toArgb() else Paper.toArgb())
            if (focused) setStroke(dp(3), Paper.toArgb())
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), disc(true))
            addState(intArrayOf(android.R.attr.state_pressed), disc(true))
            addState(intArrayOf(), disc(false))
        }
        imageTintList = ColorStateList.valueOf(Ink.toArgb())
        layoutParams = layoutParams.apply { width = dp(64); height = dp(64) }
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }
}
