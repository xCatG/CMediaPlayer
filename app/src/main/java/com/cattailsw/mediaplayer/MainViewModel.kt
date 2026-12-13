package com.cattailsw.mediaplayer

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.core.content.edit

enum class CrtMode(val title: String, val summary: String) {
    ORIGINAL("Original", "Unfiltered video"),
    FD("FD Trinitron", "Flat TV · Fine vertical grille"),
    G200("Sony G200", "17″ monitor · 0.24–0.25 mm"),
    T966("EIZO T966", "21″ monitor · 0.25 mm"),
    FW900("Sony FW900", "Wide monitor · 0.23–0.27 mm"),
    ARCADE("Arcade RGB", "Curved glass · RGB stripes"),
    LIVING_ROOM("Living Room TV", "Soft focus · Slot mask"),
    STUDIO("Studio Monitor", "Fine dot mask · Crisp lines"),
    AFTERGLOW("Afterglow", "Long phosphor trails");

    val flat get() = this == FD || this == G200 || this == T966 || this == FW900
}

enum class FrameShape(val title: String, val ratio: Float?) {
    SOURCE("Source", null), CLASSIC("4:3", 4f / 3), WIDE("16:9", 16f / 9)
}

data class Picture(
    val mode: CrtMode = CrtMode.ORIGINAL,
    val strength: Int = 100,
    val corners: Int = 0,
    val shape: FrameShape = FrameShape.SOURCE
) {
    val filtered get() = mode != CrtMode.ORIGINAL && strength > 0

    // An old zero-strength TV preference meant that playback was already unfiltered.
    internal fun forTv() = Picture(if (filtered) mode else CrtMode.ORIGINAL, shape = shape)

    internal fun preferredCrt(saved: String?) = mode.takeUnless { it == CrtMode.ORIGINAL }
        ?: CrtMode.entries.firstOrNull { it != CrtMode.ORIGINAL && it.name == saved } ?: CrtMode.FD

    companion object {
        fun restore(mode: String?, strength: Int, corners: Int, shape: String?) = Picture(
            CrtMode.entries.firstOrNull { it.name == mode } ?: CrtMode.ORIGINAL,
            strength.coerceIn(0, 100), corners.coerceIn(0, 100),
            FrameShape.entries.firstOrNull { it.name == shape } ?: FrameShape.SOURCE
        )
    }
}

// Only display preferences are persisted. Media URIs never go into this file.
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("picture", 0)
    private val tv = app.tvDevice
    private val restored = Picture.restore(
        prefs.getString("mode", null), prefs.getInt("strength", 100),
        prefs.getInt("corners", 0), prefs.getString("shape", null)
    )
    var picture by mutableStateOf(if (tv) restored.forTv() else restored)
        private set
    var lastCrt by mutableStateOf(restored.preferredCrt(prefs.getString("lastCrt", null)))
        private set

    fun change(requested: Picture) {
        val value = if (tv) requested.forTv() else requested
        picture = value
        if (tv && value.filtered) lastCrt = value.mode
        prefs.edit {
            if (tv) putString("lastCrt", lastCrt.name)
            putString("mode", value.mode.name)
            putInt("strength", value.strength)
            putInt("corners", value.corners)
            putString("shape", value.shape.name)
        }
    }
}
