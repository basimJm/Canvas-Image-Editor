package com.gitkmp.canvasimage.internal.engine

import kotlin.math.roundToInt

/** Output constraints for a render. */
internal class RenderOptions(
    /** Apply [EditRecipe.resize]; previews skip it since it only changes absolute size. */
    val applyResize: Boolean = false,
    /** Cap on the longest output edge; the image is scaled down proportionally if larger. */
    val maxLongEdge: Int? = null,
    val textRasterizer: TextRasterizer? = null,
)

/**
 * Renders an [EditRecipe] over a source image without modifying the source.
 *
 * Order: geometry → resize → adjustments → filters → layers. Resizing before the per-pixel stages
 * makes down-scaled exports cheap, and because all later stages are resolution-relative, a preview
 * rendered from a proxy matches the full-resolution export.
 */
internal object RenderPipeline {

    fun render(source: PixelImage, recipe: EditRecipe, options: RenderOptions = RenderOptions()): PixelImage {
        var image = GeometryOps.apply(source, recipe.geometry)

        val target = targetSize(image.width, image.height, recipe, options)
        if (target != null) image = GeometryOps.resize(image, target.first, target.second)

        // Pixel stages mutate in place, so never run them on the caller's buffer.
        if (image === source) image = source.copy()

        if (!recipe.adjustments.isIdentity) image = AdjustmentOps.apply(image, recipe.adjustments)
        if (recipe.filters.isNotEmpty()) image = FilterOps.apply(image, recipe.filters)
        if (recipe.layers.isNotEmpty()) LayerRenderer.draw(image, recipe.layers, options.textRasterizer)
        ShapeMask.applyInPlace(image, recipe.geometry.shape)
        return image
    }

    private fun targetSize(width: Int, height: Int, recipe: EditRecipe, options: RenderOptions): Pair<Int, Int>? {
        var w = width
        var h = height
        val resize = recipe.resize
        if (options.applyResize && resize != null) {
            w = resize.width
            h = resize.height
        }
        val cap = options.maxLongEdge
        if (cap != null && maxOf(w, h) > cap) {
            val scale = cap.toFloat() / maxOf(w, h)
            w = (w * scale).roundToInt().coerceAtLeast(1)
            h = (h * scale).roundToInt().coerceAtLeast(1)
        }
        return if (w == width && h == height) null else w to h
    }
}
