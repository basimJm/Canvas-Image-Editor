package com.gitkmp.canvasimage.internal.engine

import kotlin.math.hypot
import kotlin.math.roundToInt

internal object FilterOps {

    /**
     * Applies [specs] in order. Effect strengths that depend on size (blur radius, pixel block,
     * vignette) are relative to the image's long edge so previews match full-resolution output.
     * Input must be owned by the caller; it may be mutated.
     */
    fun apply(image: PixelImage, specs: List<FilterSpec>): PixelImage =
        specs.fold(image) { acc, spec -> if (spec.intensity <= 0f) acc else applyOne(acc, spec) }

    private fun applyOne(image: PixelImage, spec: FilterSpec): PixelImage = when (spec.type) {
        FilterType.Grayscale -> colorMap(image, spec.intensity, ::grayscale)
        FilterType.Sepia -> colorMap(image, spec.intensity, ::sepia)
        FilterType.Vintage -> colorMap(image, spec.intensity, ::vintage)
        FilterType.BlackAndWhite -> colorMap(image, spec.intensity, ::blackAndWhite)
        FilterType.Blur -> blur(image, spec.intensity)
        FilterType.Pixelate -> pixelate(image, spec.intensity)
        FilterType.Vignette -> vignette(image, spec.intensity)
    }

    private inline fun colorMap(image: PixelImage, intensity: Float, transform: (Int) -> Int): PixelImage {
        val px = image.pixels
        for (i in px.indices) {
            val original = px[i]
            val mapped = transform(original)
            px[i] = if (intensity >= 1f) mapped else mix(original, mapped, intensity)
        }
        return image
    }

    private fun mix(from: Int, to: Int, t: Float): Int = argb(
        from.alpha,
        (from.red + (to.red - from.red) * t + 0.5f).toInt(),
        (from.green + (to.green - from.green) * t + 0.5f).toInt(),
        (from.blue + (to.blue - from.blue) * t + 0.5f).toInt(),
    )

    private fun luma(p: Int): Float = 0.2126f * p.red + 0.7152f * p.green + 0.0722f * p.blue

    private fun grayscale(p: Int): Int {
        val y = (luma(p) + 0.5f).toInt()
        return argb(p.alpha, y, y, y)
    }

    private fun blackAndWhite(p: Int): Int {
        val v = if (luma(p) >= 128f) 255 else 0
        return argb(p.alpha, v, v, v)
    }

    private fun sepia(p: Int): Int {
        val r = p.red; val g = p.green; val b = p.blue
        return argb(
            p.alpha,
            (0.393f * r + 0.769f * g + 0.189f * b).toInt().toByteChannel(),
            (0.349f * r + 0.686f * g + 0.168f * b).toInt().toByteChannel(),
            (0.272f * r + 0.534f * g + 0.131f * b).toInt().toByteChannel(),
        )
    }

    /** Faded, warm, low-contrast look: lifted blacks, compressed highlights, slight desaturation and warm cast. */
    private fun vintage(p: Int): Int {
        val y = luma(p)
        fun ch(c: Int, warmShift: Float): Int {
            val desat = y + (c - y) * 0.75f
            val contrast = (desat - 128f) * 0.85f + 128f
            return (contrast * (235f / 255f) + 20f + warmShift).toInt().toByteChannel()
        }
        return argb(p.alpha, ch(p.red, 10f), ch(p.green, 3f), ch(p.blue, -8f))
    }

    private fun blur(image: PixelImage, intensity: Float): PixelImage {
        val radius = (intensity * MAX_BLUR_RADIUS_FRACTION * image.longEdge).roundToInt()
        return BlurOps.boxBlur(image, radius.coerceAtLeast(1), passes = 3)
    }

    private fun pixelate(image: PixelImage, intensity: Float): PixelImage {
        val block = (intensity * MAX_PIXEL_BLOCK_FRACTION * image.longEdge).roundToInt()
        if (block < 2) return image
        val w = image.width
        val h = image.height
        val src = image.pixels
        for (by in 0 until h step block) {
            val yEnd = minOf(by + block, h)
            for (bx in 0 until w step block) {
                val xEnd = minOf(bx + block, w)
                var a = 0; var r = 0; var g = 0; var b = 0
                for (y in by until yEnd) for (x in bx until xEnd) {
                    val p = src[y * w + x]
                    a += p.alpha; r += p.red; g += p.green; b += p.blue
                }
                val n = (yEnd - by) * (xEnd - bx)
                val avg = argb(a / n, r / n, g / n, b / n)
                for (y in by until yEnd) for (x in bx until xEnd) src[y * w + x] = avg
            }
        }
        return image
    }

    private fun vignette(image: PixelImage, intensity: Float): PixelImage {
        val w = image.width
        val h = image.height
        val cx = (w - 1) / 2f
        val cy = (h - 1) / 2f
        val maxDist = hypot(cx, cy)
        val px = image.pixels
        for (y in 0 until h) {
            val dy = y - cy
            for (x in 0 until w) {
                val d = hypot(x - cx, dy) / maxDist
                // Starts darkening at 40% of the radius, reaching full strength at the corners.
                val t = ((d - 0.4f) / 0.6f).clamp01()
                val factor = 1f - intensity * t * t
                val p = px[y * w + x]
                px[y * w + x] = argb(
                    p.alpha,
                    (p.red * factor + 0.5f).toInt(),
                    (p.green * factor + 0.5f).toInt(),
                    (p.blue * factor + 0.5f).toInt(),
                )
            }
        }
        return image
    }

    private const val MAX_BLUR_RADIUS_FRACTION = 0.02f
    private const val MAX_PIXEL_BLOCK_FRACTION = 0.05f
}
