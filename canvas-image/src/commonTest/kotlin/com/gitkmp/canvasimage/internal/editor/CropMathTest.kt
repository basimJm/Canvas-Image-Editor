package com.gitkmp.canvasimage.internal.editor

import com.gitkmp.canvasimage.CropAspectRatio
import com.gitkmp.canvasimage.internal.engine.NormRect
import kotlin.test.Test
import kotlin.test.assertEquals

class CropMathTest {
    private fun NormRect.pixelRatio(w: Int, h: Int) = ((right - left) * w) / ((bottom - top) * h)

    @Test
    fun squareCropOfLandscapeIsCenteredAndSquare() {
        val r = CropMath.centeredCrop(2000, 1000, 0, CropAspectRatio.Square)
        assertEquals(1f, r.pixelRatio(2000, 1000), 1e-4f)
        assertEquals(0.25f, r.left, 1e-4f)
    }

    @Test
    fun oddQuarterTurnsSwapTheSourceRatio() {
        // 16:9 as seen after rotation means 9:16 in source space.
        val r = CropMath.centeredCrop(2000, 1000, 1, CropAspectRatio.Ratio16x9)
        assertEquals(9f / 16f, r.pixelRatio(2000, 1000), 1e-3f)
    }

    @Test
    fun freeformKeepsFullImage() {
        assertEquals(NormRect.Full, CropMath.centeredCrop(100, 100, 0, CropAspectRatio.Freeform))
    }
}

class ViewRectToSourceTest {
    private val view = NormRect(0.25f, 0.25f, 0.75f, 0.75f)

    @Test
    fun identityGeometryReturnsTheViewRect() {
        assertEquals(view, CropMath.viewRectToSource(view, com.gitkmp.canvasimage.internal.engine.Geometry()))
    }

    @Test
    fun composesWithExistingCrop() {
        val geometry = com.gitkmp.canvasimage.internal.engine.Geometry(crop = NormRect(0.5f, 0f, 1f, 1f))
        val out = CropMath.viewRectToSource(view, geometry)
        assertEquals(0.625f, out.left, 1e-4f)
        assertEquals(0.875f, out.right, 1e-4f)
        assertEquals(0.25f, out.top, 1e-4f)
    }

    @Test
    fun undoesQuarterTurn() {
        val geometry = com.gitkmp.canvasimage.internal.engine.Geometry(quarterTurns = 1)
        val out = CropMath.viewRectToSource(NormRect(0f, 0f, 0.5f, 0.5f), geometry)
        // After a clockwise turn the view's top-left corner is the source's bottom-left.
        assertEquals(NormRect(0f, 0.5f, 0.5f, 1f), out)
    }
}
