package com.gitkmp.canvasimage.internal.engine

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()
private const val BLUE = 0xFF0000FF.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

/** 3×2 image with a distinct color per pixel: R G B / W K R. */
private fun sample() = PixelImage(3, 2, intArrayOf(RED, GREEN, BLUE, WHITE, BLACK, RED))

private fun gradient(w: Int, h: Int) = PixelImage(w, h, IntArray(w * h) { i ->
    val x = i % w
    val y = i / w
    argb(255, x * 255 / (w - 1), y * 255 / (h - 1), (x + y) * 255 / (w + h - 2))
})

private fun PixelImage.at(x: Int, y: Int) = pixels[y * width + x]

class GeometryOpsTest {
    @Test
    fun cropExtractsNormalizedRegion() {
        val out = GeometryOps.crop(sample(), NormRect(0f, 0f, 2f / 3f, 0.5f))
        assertEquals(2, out.width)
        assertEquals(1, out.height)
        assertContentEquals(intArrayOf(RED, GREEN), out.pixels)
    }

    @Test
    fun rotateClockwiseMovesTopLeftToTopRight() {
        val out = GeometryOps.rotate(sample(), 1)
        assertEquals(2, out.width)
        assertEquals(3, out.height)
        assertEquals(RED, out.at(1, 0)) // was (0,0)
        assertEquals(WHITE, out.at(0, 0)) // was (0,1)
        assertEquals(BLUE, out.at(1, 2)) // was (2,0)
    }

    @Test
    fun fourRotationsAreIdentity() {
        val src = gradient(5, 3)
        var img = src
        repeat(4) { img = GeometryOps.rotate(img, 1) }
        assertContentEquals(src.pixels, img.pixels)
    }

    @Test
    fun rotateCounterClockwiseIsInverseOfClockwise() {
        val src = gradient(4, 7)
        val back = GeometryOps.rotate(GeometryOps.rotate(src, 1), 3)
        assertContentEquals(src.pixels, back.pixels)
    }

    @Test
    fun flipHorizontalAndVertical() {
        val h = GeometryOps.flip(sample(), horizontal = true, vertical = false)
        assertContentEquals(intArrayOf(BLUE, GREEN, RED, RED, BLACK, WHITE), h.pixels)
        val v = GeometryOps.flip(sample(), horizontal = false, vertical = true)
        assertContentEquals(intArrayOf(WHITE, BLACK, RED, RED, GREEN, BLUE), v.pixels)
    }

    @Test
    fun outputSizeMatchesApplyForAllRotations() {
        val geometry = Geometry(crop = NormRect(0.1f, 0.2f, 0.9f, 0.7f))
        for (turns in 0..3) {
            val g = geometry.copy(quarterTurns = turns)
            val applied = GeometryOps.apply(gradient(40, 30), g)
            assertEquals(GeometryOps.outputSize(40, 30, g), applied.width to applied.height)
        }
    }

    @Test
    fun resizeProducesRequestedSizeUpAndDown() {
        val src = gradient(64, 48)
        val down = GeometryOps.resize(src, 10, 7)
        assertEquals(10 to 7, down.width to down.height)
        val up = GeometryOps.resize(src, 200, 150)
        assertEquals(200 to 150, up.width to up.height)
    }

    @Test
    fun resizePreservesFlatColor() {
        val flat = PixelImage.solid(33, 21, 0xFF336699.toInt())
        val out = GeometryOps.resize(flat, 5, 4)
        assertTrue(out.pixels.all { it == 0xFF336699.toInt() })
    }
}

class AdjustmentOpsTest {
    private val mid = 0xFF808080.toInt()

    private fun apply(adjustments: Adjustments, color: Int = mid) =
        AdjustmentOps.apply(PixelImage.solid(2, 2, color), adjustments).pixels[0]

    @Test
    fun identityLeavesPixelsUntouched() {
        assertEquals(mid, apply(Adjustments()))
    }

    @Test
    fun brightnessAndExposureMoveInTheExpectedDirection() {
        assertTrue(apply(Adjustments(brightness = 0.5f)).red > mid.red)
        assertTrue(apply(Adjustments(brightness = -0.5f)).red < mid.red)
        assertTrue(apply(Adjustments(exposure = 0.5f)).red > mid.red)
        assertTrue(apply(Adjustments(exposure = -0.5f)).red < mid.red)
    }

    @Test
    fun contrastExpandsAroundMidGray() {
        val light = 0xFFC0C0C0.toInt()
        val dark = 0xFF404040.toInt()
        assertTrue(apply(Adjustments(contrast = 0.5f), light).red > light.red)
        assertTrue(apply(Adjustments(contrast = 0.5f), dark).red < dark.red)
    }

    @Test
    fun fullDesaturationYieldsGray() {
        val out = apply(Adjustments(saturation = -1f), 0xFFFF3300.toInt())
        assertTrue(abs(out.red - out.green) <= 1 && abs(out.green - out.blue) <= 1)
    }

    @Test
    fun warmTemperatureShiftsRedUpAndBlueDown() {
        val out = apply(Adjustments(temperature = 1f))
        assertTrue(out.red > mid.red && out.blue < mid.blue)
    }

    @Test
    fun tintShiftsGreenChannel() {
        assertTrue(apply(Adjustments(tint = 1f)).green < mid.green)
        assertTrue(apply(Adjustments(tint = -1f)).green > mid.green)
    }

    @Test
    fun shadowsLiftDarkPixelsMoreThanBrightOnes() {
        val dark = 0xFF202020.toInt()
        val bright = 0xFFE0E0E0.toInt()
        val darkDelta = apply(Adjustments(shadows = 1f), dark).red - dark.red
        val brightDelta = apply(Adjustments(shadows = 1f), bright).red - bright.red
        assertTrue(darkDelta > brightDelta)
    }

    @Test
    fun highlightsRecoveryDarkensBrightPixels() {
        val bright = 0xFFE0E0E0.toInt()
        assertTrue(apply(Adjustments(highlights = -1f), bright).red < bright.red)
    }

    @Test
    fun sharpnessIncreasesLocalContrastAndKeepsFlatAreas() {
        val flat = PixelImage.solid(5, 5, mid)
        assertContentEquals(flat.pixels, AdjustmentOps.apply(flat.copy(), Adjustments(sharpness = 1f)).pixels)

        val edge = PixelImage(4, 1, intArrayOf(BLACK, BLACK, WHITE, WHITE))
        val sharpened = AdjustmentOps.apply(edge.copy(), Adjustments(sharpness = 1f))
        // Overshoot clamps at the extremes, but the pixels beside the edge keep full contrast.
        assertEquals(255, sharpened.at(2, 0).red)
        assertEquals(0, sharpened.at(1, 0).red)
        val soft = PixelImage(4, 1, intArrayOf(0xFF303030.toInt(), 0xFF505050.toInt(), 0xFFB0B0B0.toInt(), 0xFFD0D0D0.toInt()))
        val sharpSoft = AdjustmentOps.apply(soft.copy(), Adjustments(sharpness = 1f))
        assertTrue(sharpSoft.at(2, 0).red - sharpSoft.at(1, 0).red > soft.at(2, 0).red - soft.at(1, 0).red)
    }

    @Test
    fun valuesAreClampedAndAlphaPreserved() {
        val out = apply(Adjustments(brightness = 1f, exposure = 1f), 0x80FFFFFF.toInt())
        assertEquals(0x80, out.alpha)
        assertEquals(255, out.red)
        assertEquals(1f, Adjustments().with(AdjustmentKind.Contrast, 5f).contrast)
        assertEquals(0f, Adjustments().with(AdjustmentKind.Sharpness, -1f).sharpness)
    }
}

class FilterOpsTest {
    private fun filter(type: FilterType, intensity: Float = 1f, image: PixelImage = gradient(16, 16)) =
        FilterOps.apply(image.copy(), listOf(FilterSpec(type, intensity)))

    @Test
    fun grayscaleEqualizesChannels() {
        assertTrue(filter(FilterType.Grayscale).pixels.all { it.red == it.green && it.green == it.blue })
    }

    @Test
    fun blackAndWhiteIsStrictlyBinary() {
        assertTrue(filter(FilterType.BlackAndWhite).pixels.all { (it and 0xFFFFFF) == 0 || (it and 0xFFFFFF) == 0xFFFFFF })
    }

    @Test
    fun sepiaIsWarm() {
        val out = filter(FilterType.Sepia, image = PixelImage.solid(2, 2, 0xFF808080.toInt())).pixels[0]
        assertTrue(out.red > out.green && out.green > out.blue)
    }

    @Test
    fun vintageLiftsBlacks() {
        assertTrue(filter(FilterType.Vintage, image = PixelImage.solid(2, 2, BLACK)).pixels[0].red > 0)
    }

    @Test
    fun intensityBlendsBetweenOriginalAndEffect() {
        val src = PixelImage.solid(2, 2, RED)
        val half = filter(FilterType.Grayscale, 0.5f, src).pixels[0]
        val full = filter(FilterType.Grayscale, 1f, src).pixels[0]
        assertTrue(half.red < RED.red && half.red > full.red)
        assertContentEquals(src.pixels, filter(FilterType.Grayscale, 0f, src).pixels)
    }

    @Test
    fun blurPreservesFlatColorAndSoftensEdges() {
        val flat = PixelImage.solid(40, 40, 0xFF446688.toInt())
        assertTrue(filter(FilterType.Blur, 1f, flat).pixels.all { it == 0xFF446688.toInt() })

        val edge = PixelImage(100, 1, IntArray(100) { if (it < 50) BLACK else WHITE })
        val blurred = filter(FilterType.Blur, 1f, edge)
        assertTrue(blurred.at(49, 0).red in 1..254)
        assertTrue(blurred.at(50, 0).red in 1..254)
    }

    @Test
    fun blurDoesNotModifyItsInput() {
        val src = gradient(20, 20)
        val before = src.pixels.copyOf()
        BlurOps.boxBlur(src, 3, 3)
        assertContentEquals(before, src.pixels)
    }

    @Test
    fun pixelateMakesUniformBlocks() {
        val out = filter(FilterType.Pixelate, 1f, gradient(100, 100))
        val block = 5 // 5% of the 100px long edge
        for (by in 0 until 100 step block) for (bx in 0 until 100 step block) {
            val first = out.at(bx, by)
            for (y in by until by + block) for (x in bx until bx + block) assertEquals(first, out.at(x, y))
        }
    }

    @Test
    fun vignetteDarkensCornersNotCenter() {
        val out = filter(FilterType.Vignette, 1f, PixelImage.solid(51, 51, WHITE))
        assertEquals(WHITE, out.at(25, 25))
        assertTrue(out.at(0, 0).red < 20)
    }

    @Test
    fun filtersApplyInListOrder() {
        val src = PixelImage.solid(2, 2, 0xFFFF8000.toInt())
        val a = FilterOps.apply(src.copy(), listOf(FilterSpec(FilterType.BlackAndWhite), FilterSpec(FilterType.Sepia))).pixels[0]
        val b = FilterOps.apply(src.copy(), listOf(FilterSpec(FilterType.Sepia), FilterSpec(FilterType.BlackAndWhite))).pixels[0]
        assertTrue(a != b)
    }
}

class LayerRendererTest {
    private fun canvas() = PixelImage.solid(100, 100, WHITE)

    @Test
    fun strokePaintsAlongItsPathOnly() {
        val img = canvas()
        LayerRenderer.draw(img, listOf(StrokeLayer(1, listOf(NormPoint(0.1f, 0.5f), NormPoint(0.9f, 0.5f)), RED, 0.1f)))
        assertEquals(RED, img.at(50, 50))
        assertEquals(WHITE, img.at(50, 10))
    }

    @Test
    fun eraserRemovesEarlierInkButNotTheImage() {
        val img = canvas()
        val line = listOf(NormPoint(0.1f, 0.5f), NormPoint(0.9f, 0.5f))
        LayerRenderer.draw(
            img,
            listOf(
                StrokeLayer(1, line, RED, 0.1f),
                StrokeLayer(2, listOf(NormPoint(0.5f, 0.5f)), RED, 0.2f, erase = true),
            ),
        )
        assertEquals(WHITE, img.at(50, 50)) // ink erased, original white intact
        assertEquals(RED, img.at(15, 50))
    }

    @Test
    fun hiddenLayersAreSkipped() {
        val img = canvas()
        LayerRenderer.draw(img, listOf(StrokeLayer(1, listOf(NormPoint(0.5f, 0.5f)), RED, 0.2f, visible = false)))
        assertTrue(img.pixels.all { it == WHITE })
    }

    @Test
    fun filledRectangleCoversItsBounds() {
        val img = canvas()
        LayerRenderer.draw(img, listOf(ShapeLayer(1, ShapeKind.Rectangle, NormPoint(0.2f, 0.2f), NormPoint(0.6f, 0.6f), BLUE, 0.02f, filled = true)))
        assertEquals(BLUE, img.at(40, 40))
        assertEquals(WHITE, img.at(80, 80))
    }

    @Test
    fun outlinedEllipseLeavesCenterEmpty() {
        val img = canvas()
        LayerRenderer.draw(img, listOf(ShapeLayer(1, ShapeKind.Ellipse, NormPoint(0.2f, 0.2f), NormPoint(0.8f, 0.8f), BLUE, 0.04f)))
        assertEquals(WHITE, img.at(50, 50))
        assertEquals(BLUE, img.at(20, 50))
    }

    @Test
    fun arrowDrawsShaftAndHead() {
        val img = canvas()
        LayerRenderer.draw(img, listOf(ShapeLayer(1, ShapeKind.Arrow, NormPoint(0.1f, 0.5f), NormPoint(0.9f, 0.5f), RED, 0.03f)))
        assertEquals(RED, img.at(50, 50))
        assertTrue(img.at(83, 54) != WHITE) // on the lower barb
    }

    @Test
    fun imageOverlayIsPlacedScaledAndAlphaBlended() {
        val img = canvas()
        val sticker = PixelImage(2, 2, intArrayOf(RED, RED, 0x00000000, 0x00000000))
        LayerRenderer.draw(img, listOf(ImageLayer(1, sticker, NormPoint(0.5f, 0.5f), 0.4f)))
        assertEquals(RED, img.at(50, 35)) // upper half opaque
        assertEquals(WHITE, img.at(50, 65)) // lower half transparent
        assertEquals(WHITE, img.at(10, 10))
    }

    @Test
    fun textIsDelegatedToTheRasterizer() {
        val img = canvas()
        var requested: TextLayer? = null
        val rasterizer = TextRasterizer { layer, width ->
            requested = layer
            PixelImage.solid(width / 5, width / 10, BLACK)
        }
        val text = TextLayer(1, "Hi", NormPoint(0.5f, 0.5f), 0.1f, BLACK)
        LayerRenderer.draw(img, listOf(text), rasterizer)
        assertEquals(text, requested)
        assertEquals(BLACK, img.at(50, 50))
        assertEquals(WHITE, img.at(5, 5))
        LayerRenderer.draw(canvas(), listOf(text), null) // no rasterizer: skipped, no crash
    }

    @Test
    fun blendOverHandlesTranslucency() {
        val out = LayerRenderer.blendOver(WHITE, 0x80000000.toInt(), 1f)
        assertEquals(255, out.alpha)
        assertTrue(out.red in 120..135)
    }
}

class RenderPipelineTest {
    @Test
    fun identityRecipeReturnsAnIndependentCopy() {
        val src = gradient(8, 8)
        val out = RenderPipeline.render(src, EditRecipe())
        assertNotSame(src, out)
        assertContentEquals(src.pixels, out.pixels)
    }

    @Test
    fun sourceIsNeverModified() {
        val src = gradient(30, 20)
        val before = src.pixels.copyOf()
        val recipe = EditRecipe(
            adjustments = Adjustments(brightness = 0.4f, sharpness = 0.5f),
            filters = listOf(FilterSpec(FilterType.Sepia), FilterSpec(FilterType.Pixelate, 0.5f), FilterSpec(FilterType.Vignette)),
            layers = listOf(StrokeLayer(1, listOf(NormPoint(0.2f, 0.2f), NormPoint(0.8f, 0.8f)), RED, 0.1f)),
        )
        RenderPipeline.render(src, recipe)
        assertContentEquals(before, src.pixels)
    }

    @Test
    fun geometryThenResizeThenCapAreApplied() {
        val recipe = EditRecipe(
            geometry = Geometry(crop = NormRect(0f, 0f, 0.5f, 1f), quarterTurns = 1),
            resize = ResizeSpec(40, 80),
        )
        val src = gradient(100, 50) // crop → 50×50, rotate → 50×50
        assertEquals(50 to 50, RenderPipeline.render(src, recipe).let { it.width to it.height })
        val exported = RenderPipeline.render(src, recipe, RenderOptions(applyResize = true))
        assertEquals(40 to 80, exported.width to exported.height)
        val capped = RenderPipeline.render(src, recipe, RenderOptions(applyResize = true, maxLongEdge = 20))
        assertEquals(10 to 20, capped.width to capped.height)
    }

    @Test
    fun capNeverUpscales() {
        val out = RenderPipeline.render(gradient(10, 10), EditRecipe(), RenderOptions(maxLongEdge = 500))
        assertEquals(10 to 10, out.width to out.height)
    }

    @Test
    fun previewMatchesFullResolutionRender() {
        val full = gradient(400, 300)
        val proxy = GeometryOps.resize(full, 100, 75)
        val recipe = EditRecipe(
            geometry = Geometry(crop = NormRect(0.1f, 0.1f, 0.9f, 0.8f), quarterTurns = 1, flipHorizontal = true),
            adjustments = Adjustments(contrast = 0.3f, saturation = -0.4f),
            filters = listOf(FilterSpec(FilterType.Vignette, 0.7f)),
            layers = listOf(ShapeLayer(1, ShapeKind.Rectangle, NormPoint(0.3f, 0.3f), NormPoint(0.7f, 0.7f), RED, 0.02f, filled = true)),
        )
        val big = RenderPipeline.render(full, recipe)
        val small = RenderPipeline.render(proxy, recipe)
        // Compare after bringing both to the same size; allow resampling differences.
        val reference = GeometryOps.resize(big, small.width, small.height)
        var totalDiff = 0L
        for (i in small.pixels.indices) {
            totalDiff += abs(small.pixels[i].red - reference.pixels[i].red) + abs(small.pixels[i].green - reference.pixels[i].green)
        }
        val meanDiff = totalDiff.toDouble() / (small.pixels.size * 2)
        assertTrue(meanDiff < 6.0, "preview deviates from export by $meanDiff per channel")
    }

    @Test
    fun layersAreResolutionIndependent() {
        val recipe = EditRecipe(layers = listOf(ShapeLayer(1, ShapeKind.Rectangle, NormPoint(0.25f, 0.25f), NormPoint(0.75f, 0.75f), RED, 0.02f, filled = true)))
        for (size in listOf(64, 256)) {
            val out = RenderPipeline.render(PixelImage.solid(size, size, WHITE), recipe)
            assertEquals(RED, out.at(size / 2, size / 2))
            assertEquals(WHITE, out.at(size / 8, size / 8))
        }
    }
}
