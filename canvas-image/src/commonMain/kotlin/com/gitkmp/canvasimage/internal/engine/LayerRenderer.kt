package com.gitkmp.canvasimage.internal.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Rasterizes a [TextLayer] to an ARGB image whose width is about [targetWidthPx]; supplied by the UI layer. */
internal fun interface TextRasterizer {
    fun rasterize(layer: TextLayer, imageWidthPx: Int): PixelImage?
}

/** Draws [Layer]s onto an image using anti-aliased software rasterization. */
internal object LayerRenderer {

    /** Draws visible [layers] bottom to top onto [target], which the caller must own. */
    fun draw(target: PixelImage, layers: List<Layer>, textRasterizer: TextRasterizer? = null) {
        var ink: IntArray? = null
        fun flushInk() {
            ink?.let { compositeInk(target, it) }
            ink = null
        }
        for (layer in layers) {
            if (!layer.visible) continue
            when (layer) {
                is StrokeLayer -> {
                    val buffer = ink ?: IntArray(target.pixels.size).also { ink = it }
                    drawStroke(buffer, target.width, target.height, layer)
                }
                is ShapeLayer -> { flushInk(); drawShape(target.pixels, target.width, target.height, layer) }
                is ImageLayer -> {
                    flushInk()
                    drawBitmap(target, layer.image, layer.center, layer.widthFraction, layer.rotationDegrees)
                }
                is TextLayer -> {
                    flushInk()
                    textRasterizer?.rasterize(layer, target.width)?.let {
                        // The rasterizer sizes the bitmap for the full image width; place it at natural scale.
                        drawBitmap(target, it, layer.center, it.width.toFloat() / target.width, layer.rotationDegrees)
                    }
                }
            }
        }
        flushInk()
    }

    private fun compositeInk(target: PixelImage, ink: IntArray) {
        val px = target.pixels
        for (i in px.indices) {
            val s = ink[i]
            if (s.alpha != 0) px[i] = blendOver(px[i], s, 1f)
        }
    }

    // -- strokes ------------------------------------------------------------------------------

    private fun drawStroke(buffer: IntArray, w: Int, h: Int, s: StrokeLayer) {
        if (s.points.isEmpty()) return
        val radius = max(0.5f, s.widthFraction * w / 2f)
        val pts = s.points
        if (pts.size == 1) {
            capsule(buffer, w, h, pts[0].x * w, pts[0].y * h, pts[0].x * w, pts[0].y * h, radius, s.colorArgb, s.erase)
            return
        }
        for (i in 0 until pts.size - 1) {
            capsule(buffer, w, h, pts[i].x * w, pts[i].y * h, pts[i + 1].x * w, pts[i + 1].y * h, radius, s.colorArgb, s.erase)
        }
    }

    /** Fills a round-capped segment; shared by strokes, lines and arrows. */
    private fun capsule(
        buf: IntArray, w: Int, h: Int,
        x0: Float, y0: Float, x1: Float, y1: Float,
        radius: Float, color: Int, erase: Boolean,
    ) {
        val minX = max(0, floor(min(x0, x1) - radius - 1f).toInt())
        val maxX = min(w - 1, ceil(max(x0, x1) + radius + 1f).toInt())
        val minY = max(0, floor(min(y0, y1) - radius - 1f).toInt())
        val maxY = min(h - 1, ceil(max(y0, y1) + radius + 1f).toInt())
        val dx = x1 - x0
        val dy = y1 - y0
        val lenSq = dx * dx + dy * dy
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val px = x + 0.5f
                val py = y + 0.5f
                val t = if (lenSq == 0f) 0f else (((px - x0) * dx + (py - y0) * dy) / lenSq).clamp01()
                val dist = hypot(px - (x0 + t * dx), py - (y0 + t * dy))
                val coverage = (radius + 0.5f - dist).clamp01()
                if (coverage > 0f) paint(buf, y * w + x, color, coverage, erase)
            }
        }
    }

    private fun paint(buf: IntArray, index: Int, color: Int, coverage: Float, erase: Boolean) {
        buf[index] = if (erase) {
            val d = buf[index]
            val a = (d.alpha * (1f - coverage) + 0.5f).toInt()
            if (a == 0) 0 else (d and 0x00FFFFFF) or (a shl 24)
        } else {
            blendOver(buf[index], color, coverage)
        }
    }

    // -- shapes -------------------------------------------------------------------------------

    private fun drawShape(buf: IntArray, w: Int, h: Int, s: ShapeLayer) {
        val x0 = s.start.x * w; val y0 = s.start.y * h
        val x1 = s.end.x * w; val y1 = s.end.y * h
        val stroke = max(1f, s.strokeFraction * w)
        when (s.kind) {
            ShapeKind.Line -> capsule(buf, w, h, x0, y0, x1, y1, stroke / 2f, s.colorArgb, false)
            ShapeKind.Arrow -> {
                capsule(buf, w, h, x0, y0, x1, y1, stroke / 2f, s.colorArgb, false)
                val angle = atan2(y1 - y0, x1 - x0)
                val head = max(stroke * 4f, hypot(x1 - x0, y1 - y0) * 0.2f)
                for (side in intArrayOf(-1, 1)) {
                    val a = angle + PI.toFloat() + side * (PI.toFloat() / 6f)
                    capsule(buf, w, h, x1, y1, x1 + cos(a) * head, y1 + sin(a) * head, stroke / 2f, s.colorArgb, false)
                }
            }
            ShapeKind.Rectangle, ShapeKind.Ellipse -> drawBox(buf, w, h, s, x0, y0, x1, y1, stroke)
        }
    }

    private fun drawBox(
        buf: IntArray, w: Int, h: Int, s: ShapeLayer,
        x0: Float, y0: Float, x1: Float, y1: Float, stroke: Float,
    ) {
        val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
        val hx = abs(x1 - x0) / 2f; val hy = abs(y1 - y0) / 2f
        if (hx < 0.5f || hy < 0.5f) return
        val pad = stroke / 2f + 1f
        val minX = max(0, floor(cx - hx - pad).toInt()); val maxX = min(w - 1, ceil(cx + hx + pad).toInt())
        val minY = max(0, floor(cy - hy - pad).toInt()); val maxY = min(h - 1, ceil(cy + hy + pad).toInt())
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val px = x + 0.5f - cx
                val py = y + 0.5f - cy
                // Signed distance to the shape boundary in pixels (negative inside).
                val sd = if (s.kind == ShapeKind.Rectangle) {
                    val qx = abs(px) - hx; val qy = abs(py) - hy
                    hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f)
                } else {
                    val f = sqrt((px / hx) * (px / hx) + (py / hy) * (py / hy))
                    (f - 1f) * min(hx, hy)
                }
                val coverage = if (s.filled) (0.5f - sd).clamp01() else (stroke / 2f + 0.5f - abs(sd)).clamp01()
                if (coverage > 0f) buf[y * w + x] = blendOver(buf[y * w + x], s.colorArgb, coverage)
            }
        }
    }

    // -- bitmaps ------------------------------------------------------------------------------

    /** Draws [src] centered at [center], [widthFraction] of the target width wide, rotated clockwise. */
    private fun drawBitmap(target: PixelImage, src: PixelImage, center: NormPoint, widthFraction: Float, rotationDegrees: Float) {
        val destW = widthFraction * target.width
        if (destW < 1f) return
        val scale = destW / src.width
        val destH = src.height * scale
        val cx = center.x * target.width
        val cy = center.y * target.height
        val rad = rotationDegrees * PI.toFloat() / 180f
        val cosA = cos(rad); val sinA = sin(rad)
        val extentX = abs(destW / 2f * cosA) + abs(destH / 2f * sinA)
        val extentY = abs(destW / 2f * sinA) + abs(destH / 2f * cosA)
        val minX = max(0, floor(cx - extentX).toInt()); val maxX = min(target.width - 1, ceil(cx + extentX).toInt())
        val minY = max(0, floor(cy - extentY).toInt()); val maxY = min(target.height - 1, ceil(cy + extentY).toInt())
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                // Inverse rotation back into the source frame.
                val u = (dx * cosA + dy * sinA) / scale + src.width / 2f
                val v = (-dx * sinA + dy * cosA) / scale + src.height / 2f
                if (u < 0f || v < 0f || u >= src.width || v >= src.height) continue
                val sample = sampleBilinear(src, u - 0.5f, v - 0.5f)
                if (sample.alpha != 0) target.pixels[y * target.width + x] = blendOver(target.pixels[y * target.width + x], sample, 1f)
            }
        }
    }

    /** Bilinear sample using premultiplied alpha so transparent texels don't bleed their color into edges. */
    private fun sampleBilinear(src: PixelImage, fx: Float, fy: Float): Int {
        val x = fx.coerceIn(0f, (src.width - 1).toFloat())
        val y = fy.coerceIn(0f, (src.height - 1).toFloat())
        val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, src.width - 1); val y1 = min(y0 + 1, src.height - 1)
        val wx = x - x0; val wy = y - y0
        val p = src.pixels
        var a = 0f; var r = 0f; var g = 0f; var b = 0f
        fun accumulate(pixel: Int, weight: Float) {
            val pa = pixel.alpha * weight
            a += pa
            r += pixel.red * pa / 255f
            g += pixel.green * pa / 255f
            b += pixel.blue * pa / 255f
        }
        accumulate(p[y0 * src.width + x0], (1 - wx) * (1 - wy))
        accumulate(p[y0 * src.width + x1], wx * (1 - wy))
        accumulate(p[y1 * src.width + x0], (1 - wx) * wy)
        accumulate(p[y1 * src.width + x1], wx * wy)
        if (a <= 0f) return 0
        return argb(
            (a + 0.5f).toInt().toByteChannel(),
            (r * 255f / a + 0.5f).toInt().toByteChannel(),
            (g * 255f / a + 0.5f).toInt().toByteChannel(),
            (b * 255f / a + 0.5f).toInt().toByteChannel(),
        )
    }

    // -- compositing --------------------------------------------------------------------------

    /** Source-over of non-premultiplied [src] (alpha scaled by [coverage]) onto [dst]. */
    internal fun blendOver(dst: Int, src: Int, coverage: Float): Int {
        val sa = src.alpha / 255f * coverage
        if (sa <= 0f) return dst
        val da = dst.alpha / 255f
        val outA = sa + da * (1f - sa)
        if (outA <= 0f) return 0
        fun ch(s: Int, d: Int) = ((s * sa + d * da * (1f - sa)) / outA + 0.5f).toInt().toByteChannel()
        return argb(
            (outA * 255f + 0.5f).toInt().toByteChannel(),
            ch(src.red, dst.red), ch(src.green, dst.green), ch(src.blue, dst.blue),
        )
    }
}
