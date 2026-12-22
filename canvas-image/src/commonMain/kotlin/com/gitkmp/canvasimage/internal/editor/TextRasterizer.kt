package com.gitkmp.canvasimage.internal.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.gitkmp.canvasimage.internal.engine.PixelImage
import com.gitkmp.canvasimage.internal.engine.TextAlignment
import com.gitkmp.canvasimage.internal.engine.TextLayer
import com.gitkmp.canvasimage.internal.engine.TextRasterizer
import com.gitkmp.canvasimage.internal.engine.argb
import com.gitkmp.canvasimage.internal.engine.alpha
import com.gitkmp.canvasimage.internal.engine.blue
import com.gitkmp.canvasimage.internal.engine.green
import com.gitkmp.canvasimage.internal.engine.red
import kotlin.math.ceil

/**
 * Rasterizes text with Compose's own text engine so exported text matches what the UI shows on
 * each platform. A fresh [TextMeasurer] is created per call because measurers are not thread-safe
 * and rasterization runs on background threads.
 */
@Composable
internal fun rememberTextRasterizer(): TextRasterizer {
    val fontFamilyResolver = LocalFontFamilyResolver.current
    return remember(fontFamilyResolver) {
        TextRasterizer { layer, imageWidthPx -> rasterizeText(layer, imageWidthPx, fontFamilyResolver) }
    }
}

private fun rasterizeText(
    layer: TextLayer,
    imageWidthPx: Int,
    fontFamilyResolver: androidx.compose.ui.text.font.FontFamily.Resolver,
): PixelImage? {
    if (layer.text.isBlank()) return null
    // Density(1f) so that 1.sp == 1px: the font size is then expressed directly in output pixels.
    val density = Density(1f, 1f)
    val fontPx = (layer.sizeFraction * imageWidthPx).coerceAtLeast(4f)
    val style = TextStyle(
        color = Color(layer.colorArgb),
        fontSize = fontPx.sp,
        fontWeight = if (layer.bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = FontFamily.Default,
        textAlign = when (layer.alignment) {
            TextAlignment.Start -> TextAlign.Start
            TextAlignment.Center -> TextAlign.Center
            TextAlignment.End -> TextAlign.End
        },
    )
    val measurer = TextMeasurer(fontFamilyResolver, density, LayoutDirection.Ltr, 0)
    val maxWidth = (imageWidthPx * 0.9f).toInt().coerceAtLeast(1)
    val measured = measurer.measure(layer.text, style, constraints = Constraints(maxWidth = maxWidth))
    val width = ceil(measured.size.width.toFloat()).toInt().coerceAtLeast(1)
    val height = ceil(measured.size.height.toFloat()).toInt().coerceAtLeast(1)

    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawText(measured, topLeft = Offset.Zero)
    }
    val buffer = IntArray(width * height)
    bitmap.readPixels(buffer)
    // readPixels yields premultiplied ARGB; the engine works with straight alpha.
    for (i in buffer.indices) {
        val p = buffer[i]
        val a = p.alpha
        if (a in 1..254) buffer[i] = argb(a, p.red * 255 / a, p.green * 255 / a, p.blue * 255 / a)
    }
    return PixelImage(width, height, buffer)
}
