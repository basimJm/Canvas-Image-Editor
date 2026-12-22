package com.gitkmp.canvasimage.internal.engine

import kotlin.math.pow

internal object AdjustmentOps {

    /** Applies color adjustments in place on [image] (which the caller must own) and returns the result. */
    fun apply(image: PixelImage, adjustments: Adjustments): PixelImage {
        var result = image
        if (adjustments.hasColorChange) applyColor(result.pixels, adjustments)
        if (adjustments.sharpness > 0f) result = sharpen(result, adjustments.sharpness)
        return result
    }

    private fun applyColor(pixels: IntArray, a: Adjustments) {
        val exposureGain = 2f.pow(a.exposure * 1.5f)
        val brightness = a.brightness * 0.25f
        val contrast = 1f + a.contrast
        val saturation = 1f + a.saturation
        val warm = a.temperature * 0.12f
        val tintShift = a.tint * 0.12f
        val highlights = a.highlights * 0.3f
        val shadows = a.shadows * 0.3f

        for (i in pixels.indices) {
            val p = pixels[i]
            var r = p.red / 255f * exposureGain + warm + tintShift * 0.5f + brightness
            var g = p.green / 255f * exposureGain - tintShift + brightness
            var b = p.blue / 255f * exposureGain - warm + tintShift * 0.5f + brightness

            r = (r - 0.5f) * contrast + 0.5f
            g = (g - 0.5f) * contrast + 0.5f
            b = (b - 0.5f) * contrast + 0.5f

            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).clamp01()
            val tone = highlights * lum * lum + shadows * (1f - lum) * (1f - lum)
            r += tone; g += tone; b += tone

            val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
            r = gray + (r - gray) * saturation
            g = gray + (g - gray) * saturation
            b = gray + (b - gray) * saturation

            pixels[i] = argb(
                p.alpha,
                (r.clamp01() * 255f + 0.5f).toInt(),
                (g.clamp01() * 255f + 0.5f).toInt(),
                (b.clamp01() * 255f + 0.5f).toInt(),
            )
        }
    }

    /** Unsharp mask with a 3×3 box blur. [amount] in 0..1. */
    private fun sharpen(image: PixelImage, amount: Float): PixelImage {
        val blurred = BlurOps.boxBlur(image, radius = 1, passes = 1)
        val gain = amount * 1.5f
        val out = IntArray(image.pixels.size)
        for (i in out.indices) {
            val o = image.pixels[i]
            val b = blurred.pixels[i]
            out[i] = argb(
                o.alpha,
                (o.red + (o.red - b.red) * gain).toInt().toByteChannel(),
                (o.green + (o.green - b.green) * gain).toInt().toByteChannel(),
                (o.blue + (o.blue - b.blue) * gain).toInt().toByteChannel(),
            )
        }
        return PixelImage(image.width, image.height, out)
    }
}

internal object BlurOps {

    /** Separable box blur using running sums (O(n) regardless of [radius]); [passes] ≈ 3 approximates a Gaussian. */
    fun boxBlur(source: PixelImage, radius: Int, passes: Int): PixelImage {
        if (radius < 1 || passes < 1) return source
        val w = source.width
        val h = source.height
        // Horizontal pass writes to [tmp], vertical pass to [result]; [source] is never written.
        val tmp = IntArray(source.pixels.size)
        val result = IntArray(source.pixels.size)
        var input = source.pixels
        repeat(passes) {
            blurLine(input, tmp, w, h, radius, horizontal = true)
            blurLine(tmp, result, w, h, radius, horizontal = false)
            input = result
        }
        return PixelImage(w, h, result)
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val stride = if (horizontal) 1 else w
        val window = 2 * radius + 1
        for (line in 0 until lines) {
            val base = if (horizontal) line * w else line
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            // Edge pixels are clamped (replicated) so borders don't darken.
            for (k in -radius..radius) {
                val p = src[base + k.coerceIn(0, length - 1) * stride]
                sa += p.alpha; sr += p.red; sg += p.green; sb += p.blue
            }
            for (i in 0 until length) {
                dst[base + i * stride] = argb(sa / window, sr / window, sg / window, sb / window)
                val add = src[base + (i + radius + 1).coerceAtMost(length - 1) * stride]
                val rem = src[base + (i - radius).coerceAtLeast(0) * stride]
                sa += add.alpha - rem.alpha; sr += add.red - rem.red
                sg += add.green - rem.green; sb += add.blue - rem.blue
            }
        }
    }
}
