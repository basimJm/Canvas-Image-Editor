package com.gitkmp.canvasimage.internal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class Glyph {
    Close, Check, Undo, Redo, Reset, Crop, Rotate, Flip, Resize, Adjust, Filters, Blur,
    Draw, Text, Shapes, Stickers, Layers, Eraser, Trash, Eye, EyeOff, Up, Down, Gallery, Camera, Plus,
}

/** Stroke icon drawn on a 24×24 grid; no icon library is needed. */
@Composable
internal fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        scale(u, u, pivot = Offset.Zero) { drawGlyph(glyph, tint) }
    }
}

private val StrokeStyle = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.line(color: Color, x0: Float, y0: Float, x1: Float, y1: Float) =
    drawLine(color, Offset(x0, y0), Offset(x1, y1), strokeWidth = 1.9f, cap = StrokeCap.Round)

private fun DrawScope.poly(color: Color, close: Boolean, vararg p: Float) {
    val path = Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        if (close) close()
    }
    drawPath(path, color, style = StrokeStyle)
}

private fun DrawScope.arc(color: Color, cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float) =
    drawArc(color, startDeg, sweepDeg, false, Offset(cx - r, cy - r), Size(2 * r, 2 * r), style = StrokeStyle)

private fun DrawScope.drawGlyph(g: Glyph, c: Color) {
    when (g) {
        Glyph.Close -> { line(c, 6f, 6f, 18f, 18f); line(c, 18f, 6f, 6f, 18f) }
        Glyph.Check -> poly(c, false, 5f, 12.5f, 10f, 17.5f, 19f, 7f)
        Glyph.Undo -> undo(c)
        Glyph.Redo -> scale(-1f, 1f, pivot = Offset(12f, 12f)) { undo(c) }
        Glyph.Reset -> {
            arc(c, 12f, 12f, 8f, -60f, 300f)
            poly(c, false, 15f, 3.5f, 18.8f, 6.2f, 14.6f, 8f)
        }
        Glyph.Crop -> { poly(c, false, 6f, 2f, 6f, 18f, 22f, 18f); poly(c, false, 2f, 6f, 18f, 6f, 18f, 22f) }
        Glyph.Rotate -> {
            arc(c, 12f, 13f, 7.5f, -30f, 290f)
            poly(c, false, 15.5f, 3f, 19f, 6.3f, 14.5f, 8.2f)
        }
        Glyph.Flip -> {
            line(c, 12f, 3f, 12f, 21f)
            poly(c, true, 9f, 7f, 9f, 17f, 3.5f, 17f)
            poly(c, true, 15f, 7f, 15f, 17f, 20.5f, 17f)
        }
        Glyph.Resize -> {
            drawRoundRect(c, Offset(4f, 8f), Size(12f, 12f), androidx.compose.ui.geometry.CornerRadius(2f), style = StrokeStyle)
            line(c, 11f, 13f, 20f, 4f)
            poly(c, false, 14f, 4f, 20f, 4f, 20f, 10f)
        }
        Glyph.Adjust -> {
            line(c, 4f, 7f, 20f, 7f); line(c, 4f, 12f, 20f, 12f); line(c, 4f, 17f, 20f, 17f)
            drawCircle(c, 2.4f, Offset(9f, 7f), style = StrokeStyle)
            drawCircle(c, 2.4f, Offset(15f, 12f), style = StrokeStyle)
            drawCircle(c, 2.4f, Offset(8f, 17f), style = StrokeStyle)
        }
        Glyph.Filters -> {
            drawCircle(c, 5.5f, Offset(9f, 9.5f), style = StrokeStyle)
            drawCircle(c, 5.5f, Offset(15f, 9.5f), style = StrokeStyle)
            drawCircle(c, 5.5f, Offset(12f, 15f), style = StrokeStyle)
        }
        Glyph.Blur -> {
            val p = Path().apply {
                moveTo(12f, 3f)
                cubicTo(12f, 3f, 5.5f, 10f, 5.5f, 14.5f)
                cubicTo(5.5f, 18.1f, 8.4f, 21f, 12f, 21f)
                cubicTo(15.6f, 21f, 18.5f, 18.1f, 18.5f, 14.5f)
                cubicTo(18.5f, 10f, 12f, 3f, 12f, 3f)
            }
            drawPath(p, c, style = StrokeStyle)
        }
        Glyph.Draw -> {
            poly(c, true, 4f, 20f, 5f, 15f, 16f, 4f, 20f, 8f, 9f, 19f)
            line(c, 13.5f, 6.5f, 17.5f, 10.5f)
        }
        Glyph.Text -> { line(c, 5f, 6f, 19f, 6f); line(c, 12f, 6f, 12f, 19f); line(c, 9f, 19f, 15f, 19f) }
        Glyph.Shapes -> {
            drawCircle(c, 5f, Offset(8.5f, 8.5f), style = StrokeStyle)
            poly(c, true, 15.5f, 11f, 21f, 20f, 10f, 20f)
        }
        Glyph.Stickers -> {
            drawCircle(c, 9f, Offset(12f, 12f), style = StrokeStyle)
            drawCircle(c, 1f, Offset(9f, 10f), style = Stroke(1.4f))
            drawCircle(c, 1f, Offset(15f, 10f), style = Stroke(1.4f))
            arc(c, 12f, 12.5f, 4.5f, 25f, 130f)
        }
        Glyph.Layers -> {
            poly(c, true, 12f, 3f, 21f, 8f, 12f, 13f, 3f, 8f)
            poly(c, false, 3f, 12.5f, 12f, 17.5f, 21f, 12.5f)
            poly(c, false, 3f, 16.5f, 12f, 21.5f, 21f, 16.5f)
        }
        Glyph.Eraser -> {
            poly(c, true, 3.5f, 15f, 12f, 6f, 20.5f, 14f, 14f, 20.5f, 8f, 20.5f)
            line(c, 8f, 10f, 16.5f, 18f)
        }
        Glyph.Trash -> {
            line(c, 4f, 7f, 20f, 7f); line(c, 9f, 4f, 15f, 4f)
            poly(c, false, 6f, 7f, 7f, 20f, 17f, 20f, 18f, 7f)
            line(c, 10f, 11f, 10f, 16f); line(c, 14f, 11f, 14f, 16f)
        }
        Glyph.Eye, Glyph.EyeOff -> {
            val p = Path().apply {
                moveTo(2.5f, 12f)
                cubicTo(5f, 6.5f, 19f, 6.5f, 21.5f, 12f)
                cubicTo(19f, 17.5f, 5f, 17.5f, 2.5f, 12f)
            }
            drawPath(p, c, style = StrokeStyle)
            drawCircle(c, 3f, Offset(12f, 12f), style = StrokeStyle)
            if (g == Glyph.EyeOff) line(c, 4f, 4f, 20f, 20f)
        }
        Glyph.Up -> poly(c, false, 6f, 15f, 12f, 8f, 18f, 15f)
        Glyph.Down -> poly(c, false, 6f, 9f, 12f, 16f, 18f, 9f)
        Glyph.Gallery -> {
            drawRoundRect(c, Offset(3f, 4f), Size(18f, 16f), androidx.compose.ui.geometry.CornerRadius(3f), style = StrokeStyle)
            drawCircle(c, 1.8f, Offset(9f, 9.5f), style = StrokeStyle)
            poly(c, false, 3.5f, 17f, 9f, 13f, 13f, 16f, 16f, 13.5f, 20.5f, 17.5f)
        }
        Glyph.Camera -> {
            drawRoundRect(c, Offset(3f, 7f), Size(18f, 13f), androidx.compose.ui.geometry.CornerRadius(3f), style = StrokeStyle)
            poly(c, false, 8f, 7f, 9.5f, 4f, 14.5f, 4f, 16f, 7f)
            drawCircle(c, 3.6f, Offset(12f, 13.5f), style = StrokeStyle)
        }
        Glyph.Plus -> { line(c, 12f, 5f, 12f, 19f); line(c, 5f, 12f, 19f, 12f) }
    }
}

private fun DrawScope.undo(c: Color) {
    poly(c, false, 9f, 4.5f, 4.5f, 9f, 9f, 13.5f)
    val p = Path().apply {
        moveTo(4.5f, 9f)
        lineTo(14f, 9f)
        cubicTo(18f, 9f, 20f, 11.5f, 20f, 14.5f)
        cubicTo(20f, 17.5f, 18f, 20f, 14f, 20f)
        lineTo(9f, 20f)
    }
    drawPath(p, c, style = StrokeStyle)
}
