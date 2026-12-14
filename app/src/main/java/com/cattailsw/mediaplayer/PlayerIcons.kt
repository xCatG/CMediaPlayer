package com.cattailsw.mediaplayer

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.cattailsw.mediaplayer.ui.theme.Mint

internal enum class Glyph {
    Play, Folder, Back, Adjust, Done, Logo, Next, Info, Cast,
    Network, Link, Search, Close, Pause, ChevronDown, ChevronUp
}

@Composable
internal fun Symbol(icon: Glyph, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.minDimension / 24, pivot = Offset.Zero) {
            fun line(x: Float, y: Float, endX: Float, endY: Float) =
                drawLine(color, Offset(x, y), Offset(endX, endY), 2f, StrokeCap.Round)
            when (icon) {
                Glyph.Play -> drawPath(Path().apply {
                    moveTo(6f, 3f); lineTo(21f, 12f); lineTo(6f, 21f); close()
                }, color)
                Glyph.Folder -> drawPath(Path().apply {
                    moveTo(2f, 18f); lineTo(2f, 6f); quadraticTo(2f, 4f, 4f, 4f)
                    lineTo(9f, 4f); lineTo(12f, 7f); lineTo(20f, 7f)
                    quadraticTo(22f, 7f, 22f, 9f); lineTo(22f, 18f)
                    quadraticTo(22f, 20f, 20f, 20f); lineTo(4f, 20f)
                    quadraticTo(2f, 20f, 2f, 18f); close()
                }, color, style = Stroke(2f))
                Glyph.Back -> {
                    line(4f, 12f, 20f, 12f); line(4f, 12f, 11f, 5f); line(4f, 12f, 11f, 19f)
                }
                Glyph.Next -> { line(9f, 6f, 15f, 12f); line(15f, 12f, 9f, 18f) }
                Glyph.Done -> { line(4f, 12f, 9f, 17f); line(9f, 17f, 20f, 6f) }
                Glyph.Cast -> {
                    line(2f, 7f, 2f, 4f)
                    line(2f, 4f, 22f, 4f)
                    line(22f, 4f, 22f, 20f)
                    line(22f, 20f, 15f, 20f)
                    for (radius in listOf(5f, 10f)) {
                        drawArc(color, -90f, 90f, false, Offset(2f - radius, 20f - radius),
                            Size(radius * 2, radius * 2), style = Stroke(2f))
                    }
                    drawCircle(color, 1.5f, Offset(2f, 20f))
                }
                Glyph.Info -> {
                    drawCircle(color, 9.5f, Offset(12f, 12f), style = Stroke(2f))
                    drawCircle(color, 1.3f, Offset(12f, 7.5f))
                    line(12f, 11.5f, 12f, 16.5f)
                }
                Glyph.Adjust -> {
                    line(3f, 7f, 21f, 7f); line(3f, 17f, 21f, 17f)
                    drawCircle(color, 3f, Offset(8f, 7f)); drawCircle(color, 3f, Offset(16f, 17f))
                }
                Glyph.Network -> {
                    for (p in listOf(Offset(12f, 5f), Offset(5f, 19f), Offset(19f, 19f))) {
                        drawRoundRect(color, p - Offset(3f, 2.5f), Size(6f, 5f), CornerRadius(1f), Stroke(2f))
                    }
                    line(12f, 8f, 12f, 12f)
                    line(5f, 12f, 19f, 12f)
                    line(5f, 12f, 5f, 16f)
                    line(19f, 12f, 19f, 16f)
                }
                Glyph.Link -> {
                    drawArc(color, 90f, 180f, false, Offset(2f, 7f), Size(10f, 10f), style = Stroke(2f))
                    drawArc(color, -90f, 180f, false, Offset(12f, 7f), Size(10f, 10f), style = Stroke(2f))
                    for (y in listOf(7f, 17f)) {
                        line(7f, y, 10f, y)
                        line(14f, y, 17f, y)
                    }
                    line(8f, 12f, 16f, 12f)
                }
                Glyph.Search -> {
                    drawCircle(color, 7f, Offset(10f, 10f), style = Stroke(2f))
                    line(15f, 15f, 21f, 21f)
                }
                Glyph.Close -> { line(6f, 6f, 18f, 18f); line(6f, 18f, 18f, 6f) }
                Glyph.Pause -> {
                    drawRect(color, Offset(5f, 4f), Size(5f, 16f))
                    drawRect(color, Offset(14f, 4f), Size(5f, 16f))
                }
                Glyph.ChevronDown -> { line(6f, 9f, 12f, 15f); line(12f, 15f, 18f, 9f) }
                Glyph.ChevronUp -> { line(6f, 15f, 12f, 9f); line(12f, 9f, 18f, 15f) }
                Glyph.Logo -> {
                    drawRoundRect(Mint, Offset(1f, 3.5f), Size(22f, 17f), CornerRadius(4f), Stroke(1.6f))
                    listOf(Color(0xFFFF9293), Mint, Color(0xFF8BB3FF)).forEachIndexed { i, c ->
                        val x = 9f + i * 3.3f
                        drawLine(c, Offset(x, 7.5f + i * 1.8f), Offset(x, 16.5f - i * 1.8f), 2.2f)
                    }
                }
            }
        }
    }
}
