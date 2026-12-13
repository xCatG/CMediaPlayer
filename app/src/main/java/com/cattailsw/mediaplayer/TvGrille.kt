package com.cattailsw.mediaplayer

import java.nio.ByteBuffer
import kotlin.math.*

// SDR working buffer. Preserve mobile detail and avoid a UHD intermediate when
// the TV app only owns a Full HD surface. Keep the output stable across mode switches.
internal fun workingScale(w: Int, h: Int, tv: Boolean, screenWidth: Int, screenHeight: Int): Double {
    val fit = min(1920.0 / max(w, h), 1080.0 / min(w, h))
    if (!tv || max(w, h) <= 1920 || fit >= 1.0) return max(1.0, fit)
    val screenFit = min(max(screenWidth, screenHeight).toDouble() / max(w, h),
        min(screenWidth, screenHeight).toDouble() / min(w, h))
    return max(fit, min(1.0, screenFit))
}

// Two rows of RGBA8, independent of video content. A full HD frame needs 15 KiB.
// The first row integrates the aperture at each column. The second stores two
// luminance endpoints for the scan profile, its peak bound and the damper wires.
internal class TvGrille(val width: Int, val height: Int) {
    val length = max(width, height)
    val bytes: ByteBuffer = ByteBuffer.allocateDirect(length * 8)

    private fun put(value: Double, scale: Double) {
        bytes.put((value * scale).roundToInt().coerceIn(0, 255).toByte())
    }

    private fun stripe(x: Double): Double {
        val start = floor(x)
        return start * (.82 / 3) + (x - start - .03).coerceIn(0.0, .82 / 3)
    }

    private fun smooth(a: Double, b: Double, value: Double): Double {
        val t = ((value - a) / (b - a)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    private fun profile(y: Double, sigma: Double): Double {
        val k = -.5 / (sigma * sigma)
        return (exp(k * y * y) + exp(k * (1 - y) * (1 - y)) + exp(k * (1 + y) * (1 + y))) /
            (2.506628 * sigma)
    }

    fun update(tube: FloatArray, gridWidth: Float, gridHeight: Float, sourceHeight: Int,
               mask: Float, scan: Float, absorption: Float, wire: Float) {
        bytes.clear()
        for (i in 0 until width) {
            val x = ((2.0 * i + 1) / width - 1) * tube[3]
            val taper = tube[1] * abs(x).pow(tube[2].toDouble() - 1)
            val phase = .5 + tube[0] * x * (1 - taper / tube[2])
            val cycles = 2.0 * tube[0] * tube[3] * (1 - taper) / gridWidth
            val amount = mask * smooth(1.55, 3.5, 1.0 / cycles)
            for (c in 0..2) {
                val center = phase - c / 3.0
                val area = stripe(center + .5 * cycles) - stripe(center - .5 * cycles)
                put(1 + (max(area, 0.0) * 3 / (.82 * cycles) - 1) * amount, 64.0)
            }
            put(1 + (min(3 / .82, 1 / cycles) - 1) * amount, 64.0)
        }
        bytes.position(length * 4)
        val lines = min(sourceHeight.toDouble(), floor(gridHeight * .5)).coerceAtLeast(1.0)
        val samples = gridHeight / lines
        val phase = .25 * (1 - smooth(0.0, .4, abs(samples - 2)))
        val amount = scan * smooth(1.0, 2.23, samples)
        val peak = 1 + (profile(0.0, .24) - 1) * amount
        for (j in 0 until height) {
            val v = (j + .5) / height
            val y = abs(((1 - v) * lines + phase) % 1 - .5)
            val overlap = (.5 * (1 + wire) - abs(abs(v - .5) - .25) * gridHeight)
                .coerceIn(0.0, min(1.0, wire.toDouble()))
            put(1 + (profile(y, .24) - 1) * amount, 128.0)
            put(1 + (profile(y, .325) - 1) * amount, 128.0)
            put(peak, 128.0)
            put(1 - absorption * overlap, 255.0)
        }
        bytes.rewind()
    }
}
