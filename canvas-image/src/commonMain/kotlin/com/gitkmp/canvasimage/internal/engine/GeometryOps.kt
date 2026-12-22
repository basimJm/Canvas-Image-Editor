package com.gitkmp.canvasimage.internal.engine

import kotlin.math.floor
import kotlin.math.roundToInt

internal object GeometryOps {

    /** Output size of [apply] for the given source size, without touching pixels. */
    fun outputSize(width: Int, height: Int, geometry: Geometry): Pair<Int, Int> {
        val (x0, y0, x1, y1) = cropBounds(width, height, geometry.crop)
        val w = x1 - x0
        val h = y1 - y0
        return if (geometry.quarterTurns % 2 == 0) w to h else h to w
    }

    fun apply(source: PixelImage, geometry: Geometry): PixelImage {
        var image = crop(source, geometry.crop)
        if (geometry.flipHorizontal || geometry.flipVertical) {
            image = flip(image, geometry.flipHorizontal, geometry.flipVertical)
        }
        if (geometry.quarterTurns != 0) image = rotate(image, geometry.quarterTurns)
        return image
    }

    private data class Bounds(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    private fun cropBounds(width: Int, height: Int, crop: NormRect): Bounds {
        val x0 = (crop.left * width).roundToInt().coerceIn(0, width - 1)
        val y0 = (crop.top * height).roundToInt().coerceIn(0, height - 1)
        val x1 = (crop.right * width).roundToInt().coerceIn(x0 + 1, width)
        val y1 = (crop.bottom * height).roundToInt().coerceIn(y0 + 1, height)
        return Bounds(x0, y0, x1, y1)
    }

    fun crop(source: PixelImage, crop: NormRect): PixelImage {
        if (crop == NormRect.Full) return source
        val (x0, y0, x1, y1) = cropBounds(source.width, source.height, crop)
        val w = x1 - x0
        val h = y1 - y0
        val out = IntArray(w * h)
        for (y in 0 until h) {
            source.pixels.copyInto(out, y * w, (y + y0) * source.width + x0, (y + y0) * source.width + x1)
        }
        return PixelImage(w, h, out)
    }

    fun flip(source: PixelImage, horizontal: Boolean, vertical: Boolean): PixelImage {
        val w = source.width
        val h = source.height
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = if (vertical) h - 1 - y else y
            if (horizontal) {
                for (x in 0 until w) out[y * w + x] = source.pixels[sy * w + (w - 1 - x)]
            } else {
                source.pixels.copyInto(out, y * w, sy * w, sy * w + w)
            }
        }
        return PixelImage(w, h, out)
    }

    /** Rotates clockwise by [quarterTurns] × 90°. */
    fun rotate(source: PixelImage, quarterTurns: Int): PixelImage {
        val turns = ((quarterTurns % 4) + 4) % 4
        if (turns == 0) return source
        val w = source.width
        val h = source.height
        val src = source.pixels
        if (turns == 2) {
            val out = IntArray(w * h)
            for (i in 0 until w * h) out[i] = src[w * h - 1 - i]
            return PixelImage(w, h, out)
        }
        val out = IntArray(w * h)
        // New image is h wide and w tall.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dst = if (turns == 1) x * h + (h - 1 - y) else (w - 1 - x) * h + y
                out[dst] = src[y * w + x]
            }
        }
        return PixelImage(h, w, out)
    }

    /**
     * Resamples to [width]×[height]. Large reductions are done by repeated 2×2 averaging first,
     * which avoids aliasing, then finished with bilinear interpolation.
     */
    fun resize(source: PixelImage, width: Int, height: Int): PixelImage {
        require(width > 0 && height > 0) { "Target must be positive" }
        if (source.width == width && source.height == height) return source
        var current = source
        while (current.width >= width * 2 && current.width >= 2 && current.height >= height * 2 && current.height >= 2) {
            current = halve(current)
        }
        return if (current.width == width && current.height == height) current else bilinear(current, width, height)
    }

    private fun halve(src: PixelImage): PixelImage {
        val w = src.width / 2
        val h = src.height / 2
        val out = IntArray(w * h)
        val p = src.pixels
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = (2 * y) * src.width + 2 * x
                val a = p[i]; val b = p[i + 1]; val c = p[i + src.width]; val d = p[i + src.width + 1]
                out[y * w + x] = argb(
                    (a.alpha + b.alpha + c.alpha + d.alpha + 2) shr 2,
                    (a.red + b.red + c.red + d.red + 2) shr 2,
                    (a.green + b.green + c.green + d.green + 2) shr 2,
                    (a.blue + b.blue + c.blue + d.blue + 2) shr 2,
                )
            }
        }
        return PixelImage(w, h, out)
    }

    private fun bilinear(src: PixelImage, width: Int, height: Int): PixelImage {
        val out = IntArray(width * height)
        val xScale = src.width.toFloat() / width
        val yScale = src.height.toFloat() / height
        for (y in 0 until height) {
            val fy = ((y + 0.5f) * yScale - 0.5f).coerceIn(0f, (src.height - 1).toFloat())
            val y0 = floor(fy).toInt()
            val y1 = minOf(y0 + 1, src.height - 1)
            val wy = fy - y0
            for (x in 0 until width) {
                val fx = ((x + 0.5f) * xScale - 0.5f).coerceIn(0f, (src.width - 1).toFloat())
                val x0 = floor(fx).toInt()
                val x1 = minOf(x0 + 1, src.width - 1)
                val wx = fx - x0
                out[y * width + x] = lerp4(
                    src.pixels[y0 * src.width + x0], src.pixels[y0 * src.width + x1],
                    src.pixels[y1 * src.width + x0], src.pixels[y1 * src.width + x1], wx, wy,
                )
            }
        }
        return PixelImage(width, height, out)
    }

    internal fun lerp4(p00: Int, p10: Int, p01: Int, p11: Int, wx: Float, wy: Float): Int {
        fun ch(shift: Int): Int {
            val a = (p00 shr shift) and 0xFF
            val b = (p10 shr shift) and 0xFF
            val c = (p01 shr shift) and 0xFF
            val d = (p11 shr shift) and 0xFF
            val top = a + (b - a) * wx
            val bottom = c + (d - c) * wx
            return (top + (bottom - top) * wy + 0.5f).toInt().toByteChannel()
        }
        return argb(ch(24), ch(16), ch(8), ch(0))
    }
}
