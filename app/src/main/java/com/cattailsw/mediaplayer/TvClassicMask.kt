package com.cattailsw.mediaplayer

import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** A complete classic CRT mask period. RGB stores channel gains, A their common upper bound. */
internal class TvClassicMask(pattern: Int, strength: Float) {
    val width = 6 // two RGB triplets, enough for staggered rows
    val height = when (pattern) {
        0 -> 1
        1 -> 5
        2 -> 3
        else -> error("Unsupported TV mask")
    }
    val bytes: ByteBuffer = ByteBuffer.allocateDirect(width * height * 4)

    init {
        val mean = .65 + .95 / 3
        val brightest = when (pattern) {
            1 -> 1.04 / .908
            2 -> 1.08 / .82
            else -> 1.0
        }
        fun put(gain: Double) {
            val value = 1.0 + strength * (gain - 1.0)
            bytes.put((value * 128).roundToInt().coerceIn(0, 255).toByte())
        }
        for (y in 0 until height) for (x in 0 until width) {
            val metal = when (pattern) {
                1 -> (if ((y + 2 * (x / 3)) % 5 == 0) .38 else 1.04) / .908
                2 -> (if ((y + x % 2) % 3 == 0) .30 else 1.08) / .82
                else -> 1.0
            }
            for (c in 0..2) put((if (x % 3 == c) 1.60 else .65) * metal / mean)
            put(1.60 * brightest / mean)
        }
        bytes.flip()
    }
}
