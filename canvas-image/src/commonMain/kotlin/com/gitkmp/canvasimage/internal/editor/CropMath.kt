package com.gitkmp.canvasimage.internal.editor

import com.gitkmp.canvasimage.CropAspectRatio
import com.gitkmp.canvasimage.internal.engine.Geometry
import com.gitkmp.canvasimage.internal.engine.NormRect

internal object CropMath {
    /**
     * Converts a rect chosen on the *displayed* image (after the current crop, flip and rotation) into
     * the source-space crop stored in the recipe, composing it with the crop already applied.
     */
    fun viewRectToSource(view: NormRect, geometry: Geometry): NormRect {
        var x0 = view.left; var y0 = view.top; var x1 = view.right; var y1 = view.bottom
        // Undo the clockwise quarter turns: a clockwise turn maps (x, y) to (1 - y, x).
        repeat(geometry.quarterTurns) {
            val nx0 = y0; val nx1 = y1; val ny0 = 1f - x1; val ny1 = 1f - x0
            x0 = nx0; x1 = nx1; y0 = ny0; y1 = ny1
        }
        if (geometry.flipHorizontal) { val a = 1f - x1; x1 = 1f - x0; x0 = a }
        if (geometry.flipVertical) { val a = 1f - y1; y1 = 1f - y0; y0 = a }
        val c = geometry.crop
        fun ox(v: Float) = (c.left + v.coerceIn(0f, 1f) * c.width).coerceIn(0f, 1f)
        fun oy(v: Float) = (c.top + v.coerceIn(0f, 1f) * c.height).coerceIn(0f, 1f)
        return NormRect(ox(x0), oy(y0), maxOf(ox(x1), ox(x0) + MIN_SIZE).coerceAtMost(1f), maxOf(oy(y1), oy(y0) + MIN_SIZE).coerceAtMost(1f))
            .let { if (it.right <= it.left || it.bottom <= it.top) c else it }
    }

    private const val MIN_SIZE = 0.01f

    /**
     * Largest centered crop of a [srcWidth]×[srcHeight] source whose *visible* aspect ratio, after
     * [quarterTurns] rotations, equals [ratio]. The rect is in source space (as stored in the recipe).
     * Freeform and Original keep the full image.
     */
    fun centeredCrop(srcWidth: Int, srcHeight: Int, quarterTurns: Int, ratio: CropAspectRatio): NormRect {
        if (ratio !is CropAspectRatio.Fixed) return NormRect.Full
        val visible = ratio.width.toFloat() / ratio.height
        val inSource = if (quarterTurns % 2 == 1) 1f / visible else visible
        val srcRatio = srcWidth.toFloat() / srcHeight
        val w: Float
        val h: Float
        if (srcRatio > inSource) {
            h = 1f
            w = inSource / srcRatio
        } else {
            w = 1f
            h = srcRatio / inSource
        }
        return NormRect((1f - w) / 2f, (1f - h) / 2f, (1f + w) / 2f, (1f + h) / 2f)
    }
}
