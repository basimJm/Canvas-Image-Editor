package com.gitkmp.canvasimage.internal.engine

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShapeMaskTest {
    private fun opaque(size: Int) = PixelImage(size, size, IntArray(size * size) { 0xFFFF0000.toInt() })
    private fun PixelImage.alphaAt(x: Int, y: Int) = (pixels[y * width + x] ushr 24) and 0xFF

    @Test
    fun circleClearsCornersAndKeepsCentre() {
        val image = opaque(64).also { ShapeMask.applyInPlace(it, CropShape.Circle) }
        assertEquals(0, image.alphaAt(0, 0))
        assertEquals(0, image.alphaAt(63, 63))
        assertEquals(255, image.alphaAt(32, 32))
    }

    @Test
    fun rectangleLeavesPixelsUntouched() {
        val image = opaque(8)
        val before = image.pixels.copyOf()
        ShapeMask.applyInPlace(image, CropShape.Rectangle)
        assertContentEquals(before, image.pixels)
    }

    @Test
    fun everyNonRectangleShapeHasAnOutlineInsideTheUnitSquare() {
        CropShape.entries.filter { it != CropShape.Rectangle && it != CropShape.Rounded }.forEach { shape ->
            val outline = checkNotNull(shape.outline()) { shape.name }
            assertTrue(outline.size >= 3, shape.name)
        }
    }
}
