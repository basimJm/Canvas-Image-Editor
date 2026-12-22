package com.gitkmp.canvasimage.internal.engine

/**
 * Platform-independent raster: [pixels] are non-premultiplied ARGB ints in row-major order.
 *
 * Instances are treated as immutable once handed to another component; pipeline stages that
 * mutate do so only on buffers they allocated themselves.
 */
internal class PixelImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "Image must be non-empty: ${width}x$height" }
        require(pixels.size == width * height) { "Pixel buffer size ${pixels.size} != ${width}x$height" }
    }

    val longEdge: Int get() = maxOf(width, height)

    fun copy(): PixelImage = PixelImage(width, height, pixels.copyOf())

    companion object {
        fun solid(width: Int, height: Int, argb: Int): PixelImage =
            PixelImage(width, height, IntArray(width * height) { argb })
    }
}

internal inline val Int.alpha: Int get() = this ushr 24
internal inline val Int.red: Int get() = (this shr 16) and 0xFF
internal inline val Int.green: Int get() = (this shr 8) and 0xFF
internal inline val Int.blue: Int get() = this and 0xFF

internal fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

internal fun Float.clamp01(): Float = if (this < 0f) 0f else if (this > 1f) 1f else this

internal fun Int.toByteChannel(): Int = if (this < 0) 0 else if (this > 255) 255 else this
