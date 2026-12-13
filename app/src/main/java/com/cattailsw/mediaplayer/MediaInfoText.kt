package com.cattailsw.mediaplayer

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

internal object MediaInfoText {
    private val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB", "PiB", "EiB")

    fun bytes(value: Long): String? {
        if (value <= 0) return null
        if (value == 1L) return "1 byte"
        val exact = String.format(Locale.US, "%,d bytes", value)
        if (value < 1024) return exact

        val unit = (63 - value.countLeadingZeroBits()) / 10
        val divisor = 1L shl (10 * unit)
        val size = value.toBigDecimal().divide(divisor.toBigDecimal(), 2, RoundingMode.HALF_UP)
        return "${size.stripTrailingZeros().toPlainString()} ${units[unit]} ($exact)"
    }

    fun bitrate(bps: Long): String? {
        if (bps <= 0) return null
        val mega = bps >= 1_000_000
        val rate = BigDecimal.valueOf(bps, if (mega) 6 else 3)
            .setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (mega) "$rate Mb/s" else "$rate kb/s"
    }

    // Round once, including for files whose bit-millisecond product exceeds Long.MAX_VALUE.
    fun overallBitrate(sizeBytes: Long, durationMs: Long): Long? {
        if (sizeBytes <= 0 || durationMs <= 0) return null
        val numerator = sizeBytes.toBigInteger() * 8_000L.toBigInteger()
        val bps = (numerator + (durationMs / 2).toBigInteger()) / durationMs.toBigInteger()
        return bps.takeIf { it.bitLength() in 1..63 }?.toLong()
    }

    fun duration(ms: Long): String? {
        if (ms <= 0) return null
        val seconds = ms / 1000
        val minutes = seconds / 60
        return if (minutes < 60) {
            String.format(Locale.US, "%d:%02d", minutes, seconds % 60)
        } else {
            String.format(Locale.US, "%d:%02d:%02d", minutes / 60, minutes % 60, seconds % 60)
        }
    }

    fun frameRate(fps: Float): String? {
        if (!fps.isFinite() || fps <= 0f) return null
        val rate = fps.toBigDecimal().setScale(3, RoundingMode.HALF_UP)
        if (rate.signum() == 0) return "<0.001 fps"
        return "${rate.stripTrailingZeros().toPlainString()} fps"
    }

    fun sampleRate(hz: Int): String? {
        if (hz <= 0) return null
        return "${BigDecimal.valueOf(hz.toLong(), 3).stripTrailingZeros().toPlainString()} kHz"
    }

    fun channels(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "Mono"
        count == 2 -> "Stereo (2 channels)"
        else -> "$count channels"
    }
}
