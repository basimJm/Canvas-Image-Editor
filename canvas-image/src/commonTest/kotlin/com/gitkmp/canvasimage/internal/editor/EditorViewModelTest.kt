package com.gitkmp.canvasimage.internal.editor

import com.gitkmp.canvasimage.CanvasImageConfig
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.ExportConfig
import com.gitkmp.canvasimage.ExportFormat
import com.gitkmp.canvasimage.ImageSizeLimits
import com.gitkmp.canvasimage.internal.engine.AdjustmentKind
import com.gitkmp.canvasimage.internal.engine.EditRecipe
import com.gitkmp.canvasimage.internal.engine.FilterType
import com.gitkmp.canvasimage.internal.engine.ImageCodec
import com.gitkmp.canvasimage.internal.engine.InsufficientMemoryException
import com.gitkmp.canvasimage.internal.engine.NormPoint
import com.gitkmp.canvasimage.internal.engine.NormRect
import com.gitkmp.canvasimage.internal.engine.PixelImage
import com.gitkmp.canvasimage.internal.engine.ResizeSpec
import com.gitkmp.canvasimage.internal.engine.ShapeKind
import com.gitkmp.canvasimage.internal.engine.ShapeLayer
import com.gitkmp.canvasimage.internal.engine.StrokeLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeCodec(
    private val image: PixelImage = PixelImage.solid(200, 100, 0xFF808080.toInt()),
    var decodeFailure: Throwable? = null,
    var encodeFailure: Throwable? = null,
) : ImageCodec {
    var lastMaxLongEdge: Int? = null
    var lastEncoded: PixelImage? = null
    var lastFormat: ExportFormat? = null
    var lastQuality: Int? = null

    override suspend fun decode(uri: String, maxLongEdge: Int?): PixelImage {
        lastMaxLongEdge = maxLongEdge
        decodeFailure?.let { throw it }
        return image
    }

    override suspend fun encode(image: PixelImage, format: ExportFormat, quality: Int): ByteArray {
        encodeFailure?.let { throw it }
        lastEncoded = image
        lastFormat = format
        lastQuality = quality
        return byteArrayOf(1, 2, 3)
    }
}

class EditorViewModelTest {
    private fun viewModel(
        config: CanvasImageConfig = CanvasImageConfig.Default,
        codec: ImageCodec = FakeCodec(),
    ) = EditorViewModel(config, codec, scope = CoroutineScope(Dispatchers.Unconfined), workDispatcher = Dispatchers.Unconfined)

    private fun loaded(config: CanvasImageConfig = CanvasImageConfig.Default, codec: ImageCodec = FakeCodec()) =
        viewModel(config, codec).also { it.dispatch(EditorIntent.Load("img")) }

    private suspend fun EditorViewModel.drainEffects(): List<EditorEffect> {
        closeEffects()
        return effects.toList()
    }

    // ---- loading ---------------------------------------------------------------------------

    @Test
    fun loadingProducesReadyStateWithPreview() {
        val vm = loaded()
        val s = vm.state.value
        assertEquals(EditorStatus.Ready, s.status)
        assertEquals(200 to 100, s.sourceWidth to s.sourceHeight)
        assertNotNull(s.preview)
        assertFalse(s.isRendering)
    }

    @Test
    fun loadPassesConfiguredInputLimitToCodec() {
        val codec = FakeCodec()
        loaded(CanvasImageConfig { sizeLimits = ImageSizeLimits(maxInputLongEdge = 1234) }, codec)
        assertEquals(1234, codec.lastMaxLongEdge)
    }

    @Test
    fun largeSourcesGetADownscaledPreviewProxy() {
        val vm = loaded(codec = FakeCodec(PixelImage.solid(4096, 1024, 0xFF808080.toInt())))
        val preview = assertNotNull(vm.state.value.preview)
        assertEquals(2048, preview.width)
        assertEquals(512, preview.height)
        assertEquals(4096, vm.state.value.sourceWidth)
    }

    @Test
    fun decodeFailureIsReportedAsErrorAndEffect() = runTest {
        val vm = loaded(codec = FakeCodec(decodeFailure = IllegalStateException("bad")))
        assertEquals(EditorStatus.Idle, vm.state.value.status)
        assertIs<CanvasImageError.DecodeFailed>(vm.state.value.error)
        assertIs<EditorEffect.Failed>(vm.drainEffects().single())
    }

    @Test
    fun outOfMemoryDuringDecodeMapsToOutOfMemoryError() {
        val vm = loaded(codec = FakeCodec(decodeFailure = InsufficientMemoryException()))
        assertIs<CanvasImageError.OutOfMemory>(vm.state.value.error)
    }

    @Test
    fun editsAreIgnoredUntilTheImageIsLoaded() {
        val vm = viewModel()
        vm.dispatch(EditorIntent.RotateClockwise)
        assertEquals(EditRecipe(), vm.state.value.recipe)
        assertFalse(vm.state.value.canUndo)
    }

    // ---- geometry --------------------------------------------------------------------------

    @Test
    fun rotationUpdatesPreviewDimensions() {
        val vm = loaded()
        vm.dispatch(EditorIntent.RotateClockwise)
        val preview = assertNotNull(vm.state.value.preview)
        assertEquals(100 to 200, preview.width to preview.height)
        assertEquals(1, vm.state.value.recipe.geometry.quarterTurns)
    }

    @Test
    fun counterClockwiseWrapsAround() {
        val vm = loaded()
        vm.dispatch(EditorIntent.RotateCounterClockwise)
        assertEquals(3, vm.state.value.recipe.geometry.quarterTurns)
    }

    @Test
    fun flipsAreAppliedInViewSpaceAfterRotation() {
        val vm = loaded()
        vm.dispatch(EditorIntent.FlipHorizontal)
        assertTrue(vm.state.value.recipe.geometry.flipHorizontal)
        vm.dispatch(EditorIntent.RotateClockwise)
        vm.dispatch(EditorIntent.FlipHorizontal) // visually horizontal == source vertical now
        val g = vm.state.value.recipe.geometry
        assertTrue(g.flipHorizontal && g.flipVertical)
        vm.dispatch(EditorIntent.FlipVertical) // visually vertical == source horizontal: toggles it off
        assertFalse(vm.state.value.recipe.geometry.flipHorizontal)
    }

    @Test
    fun cropChangesPreviewSize() {
        val vm = loaded()
        vm.dispatch(EditorIntent.SetCrop(NormRect(0f, 0f, 0.5f, 0.5f)))
        val preview = assertNotNull(vm.state.value.preview)
        assertEquals(100 to 50, preview.width to preview.height)
    }

    // ---- history ---------------------------------------------------------------------------

    @Test
    fun undoRedoWalkThroughHistory() {
        val vm = loaded()
        vm.dispatch(EditorIntent.RotateClockwise)
        vm.dispatch(EditorIntent.FlipHorizontal)
        assertEquals(2, vm.state.value.undoStack.size)

        vm.dispatch(EditorIntent.Undo)
        assertFalse(vm.state.value.recipe.geometry.flipHorizontal)
        assertEquals(1, vm.state.value.recipe.geometry.quarterTurns)
        assertTrue(vm.state.value.canRedo)

        vm.dispatch(EditorIntent.Undo)
        assertEquals(EditRecipe(), vm.state.value.recipe)
        assertFalse(vm.state.value.canUndo)

        vm.dispatch(EditorIntent.Redo)
        vm.dispatch(EditorIntent.Redo)
        // After a quarter turn the visual horizontal flip is stored as a source-space vertical flip.
        assertTrue(vm.state.value.recipe.geometry.flipVertical)
        assertFalse(vm.state.value.canRedo)
        // The preview follows the recipe through history.
        assertEquals(100, vm.state.value.preview!!.width)
    }

    @Test
    fun newEditClearsRedoStack() {
        val vm = loaded()
        vm.dispatch(EditorIntent.RotateClockwise)
        vm.dispatch(EditorIntent.Undo)
        vm.dispatch(EditorIntent.FlipVertical)
        assertFalse(vm.state.value.canRedo)
    }

    @Test
    fun undoAndRedoOnEmptyStacksAreNoOps() {
        val vm = loaded()
        val before = vm.state.value
        vm.dispatch(EditorIntent.Undo)
        vm.dispatch(EditorIntent.Redo)
        assertEquals(before, vm.state.value)
    }

    @Test
    fun aSliderGestureIsOneUndoStep() {
        val vm = loaded()
        listOf(0.1f, 0.3f, 0.6f).forEach {
            vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Brightness, it, commit = false))
        }
        assertFalse(vm.state.value.canUndo) // not committed yet
        assertEquals(0.6f, vm.state.value.recipe.adjustments.brightness)
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Brightness, 0.6f, commit = true))
        assertEquals(1, vm.state.value.undoStack.size)

        vm.dispatch(EditorIntent.Undo)
        assertEquals(0f, vm.state.value.recipe.adjustments.brightness)
    }

    @Test
    fun aGestureEndingWhereItStartedAddsNoHistory() {
        val vm = loaded()
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Contrast, 0.5f, commit = false))
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Contrast, 0f, commit = true))
        assertFalse(vm.state.value.canUndo)
        assertEquals(EditRecipe(), vm.state.value.recipe)
    }

    @Test
    fun historyIsBounded() {
        val vm = loaded()
        repeat(150) { vm.dispatch(EditorIntent.RotateClockwise) }
        assertEquals(100, vm.state.value.undoStack.size)
    }

    @Test
    fun resetRestoresOriginalAndIsUndoable() {
        val vm = loaded()
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Saturation, 0.5f))
        vm.dispatch(EditorIntent.SetFilter(FilterType.Sepia, 1f))
        vm.dispatch(EditorIntent.Reset)
        assertEquals(EditRecipe(), vm.state.value.recipe)
        assertFalse(vm.state.value.hasChanges)

        vm.dispatch(EditorIntent.Undo)
        assertEquals(0.5f, vm.state.value.recipe.adjustments.saturation)
        assertEquals(1, vm.state.value.recipe.filters.size)
    }

    @Test
    fun resetOnUntouchedImageDoesNothing() {
        val vm = loaded()
        vm.dispatch(EditorIntent.Reset)
        assertFalse(vm.state.value.canUndo)
    }

    // ---- filters & adjustments -------------------------------------------------------------

    @Test
    fun filterStackKeepsOrderUpdatesInPlaceAndRemovesAtZero() {
        val vm = loaded()
        vm.dispatch(EditorIntent.SetFilter(FilterType.Sepia, 1f))
        vm.dispatch(EditorIntent.SetFilter(FilterType.Vignette, 0.5f))
        vm.dispatch(EditorIntent.SetFilter(FilterType.Sepia, 0.3f))
        assertEquals(listOf(FilterType.Sepia, FilterType.Vignette), vm.state.value.recipe.filters.map { it.type })
        assertEquals(0.3f, vm.state.value.recipe.filters.first().intensity)

        vm.dispatch(EditorIntent.SetFilter(FilterType.Sepia, 0f))
        assertEquals(listOf(FilterType.Vignette), vm.state.value.recipe.filters.map { it.type })
        vm.dispatch(EditorIntent.ClearFilters)
        assertTrue(vm.state.value.recipe.filters.isEmpty())
    }

    @Test
    fun resetAdjustmentsKeepsOtherEdits() {
        val vm = loaded()
        vm.dispatch(EditorIntent.RotateClockwise)
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Exposure, 0.4f))
        vm.dispatch(EditorIntent.ResetAdjustments)
        assertTrue(vm.state.value.recipe.adjustments.isIdentity)
        assertEquals(1, vm.state.value.recipe.geometry.quarterTurns)
    }

    @Test
    fun adjustmentValuesAreClamped() {
        val vm = loaded()
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Brightness, 9f))
        assertEquals(1f, vm.state.value.recipe.adjustments.brightness)
    }

    // ---- layers ----------------------------------------------------------------------------

    private fun shape(id: Long = 0) =
        ShapeLayer(id, ShapeKind.Rectangle, NormPoint(0.1f, 0.1f), NormPoint(0.5f, 0.5f), 0xFFFF0000.toInt(), 0.02f)

    @Test
    fun addedLayersGetUniqueIdsAndSelection() {
        val vm = loaded()
        vm.dispatch(EditorIntent.AddLayer(shape()))
        vm.dispatch(EditorIntent.AddLayer(shape()))
        val layers = vm.state.value.recipe.layers
        assertEquals(listOf(1L, 2L), layers.map { it.id })
        assertEquals(2L, vm.state.value.selectedLayerId)
    }

    @Test
    fun brushStrokeGestureIsASingleUndoStep() {
        val vm = loaded()
        val start = StrokeLayer(0, listOf(NormPoint(0.1f, 0.1f)), 0xFF000000.toInt(), 0.02f)
        vm.dispatch(EditorIntent.AddLayer(start, commit = false))
        val id = vm.state.value.recipe.layers.single().id
        var stroke = start.copy(id = id)
        for (i in 1..5) {
            stroke = stroke.copy(points = stroke.points + NormPoint(0.1f + i * 0.1f, 0.5f))
            vm.dispatch(EditorIntent.UpdateLayer(stroke, commit = i == 5))
        }
        assertEquals(1, vm.state.value.undoStack.size)
        assertEquals(6, (vm.state.value.recipe.layers.single() as StrokeLayer).points.size)
        vm.dispatch(EditorIntent.Undo)
        assertTrue(vm.state.value.recipe.layers.isEmpty())
        assertNull(vm.state.value.selectedLayerId)
    }

    @Test
    fun removeAndReorderLayers() {
        val vm = loaded()
        repeat(3) { vm.dispatch(EditorIntent.AddLayer(shape())) }
        vm.dispatch(EditorIntent.MoveLayer(1, toIndex = 2))
        assertEquals(listOf(2L, 3L, 1L), vm.state.value.recipe.layers.map { it.id })
        vm.dispatch(EditorIntent.SelectLayer(3))
        vm.dispatch(EditorIntent.RemoveLayer(3))
        assertEquals(listOf(2L, 1L), vm.state.value.recipe.layers.map { it.id })
        assertNull(vm.state.value.selectedLayerId)
    }

    @Test
    fun hidingALayerIsAnUndoableEdit() {
        val vm = loaded()
        vm.dispatch(EditorIntent.AddLayer(shape()))
        val layer = vm.state.value.recipe.layers.single()
        vm.dispatch(EditorIntent.UpdateLayer(layer.withVisible(false)))
        assertFalse(vm.state.value.recipe.layers.single().visible)
        vm.dispatch(EditorIntent.Undo)
        assertTrue(vm.state.value.recipe.layers.single().visible)
    }

    // ---- feature gating --------------------------------------------------------------------

    @Test
    fun disabledFeaturesAreRejectedByTheEngine() {
        val vm = loaded(CanvasImageConfig { features = setOf(EditorFeature.Rotate) })
        val before = vm.state.value.recipe
        vm.dispatch(EditorIntent.SetCrop(NormRect(0f, 0f, 0.5f, 0.5f)))
        vm.dispatch(EditorIntent.FlipHorizontal)
        vm.dispatch(EditorIntent.SetResize(ResizeSpec(10, 10)))
        vm.dispatch(EditorIntent.SetAdjustment(AdjustmentKind.Brightness, 0.5f))
        vm.dispatch(EditorIntent.SetFilter(FilterType.Grayscale, 1f))
        vm.dispatch(EditorIntent.AddLayer(shape()))
        vm.dispatch(EditorIntent.SelectTool(EditorFeature.Crop))
        assertEquals(before, vm.state.value.recipe)
        assertNull(vm.state.value.activeTool)

        vm.dispatch(EditorIntent.RotateClockwise)
        assertEquals(1, vm.state.value.recipe.geometry.quarterTurns)
        vm.dispatch(EditorIntent.SelectTool(EditorFeature.Rotate))
        assertEquals(EditorFeature.Rotate, vm.state.value.activeTool)
    }

    @Test
    fun blurNeedsItsOwnFeatureFlag() {
        val vm = loaded(CanvasImageConfig { features = setOf(EditorFeature.Filters) })
        vm.dispatch(EditorIntent.SetFilter(FilterType.Blur, 1f))
        assertTrue(vm.state.value.recipe.filters.isEmpty())
        vm.dispatch(EditorIntent.SetFilter(FilterType.Sepia, 1f))
        assertEquals(1, vm.state.value.recipe.filters.size)
        vm.dispatch(EditorIntent.SetFilterStack(listOf(
            com.gitkmp.canvasimage.internal.engine.FilterSpec(FilterType.Blur),
            com.gitkmp.canvasimage.internal.engine.FilterSpec(FilterType.Grayscale),
        )))
        assertEquals(listOf(FilterType.Grayscale), vm.state.value.recipe.filters.map { it.type })
    }

    // ---- export ----------------------------------------------------------------------------

    @Test
    fun exportRendersFullResolutionWithConfiguredFormat() = runTest {
        val codec = FakeCodec(PixelImage.solid(4000, 3000, 0xFF808080.toInt()))
        val vm = loaded(CanvasImageConfig { export = ExportConfig(ExportFormat.Png, 77) }, codec)
        vm.dispatch(EditorIntent.RotateClockwise)
        vm.dispatch(EditorIntent.Export)

        val exported = assertIs<EditorEffect.Exported>(vm.drainEffects().single()).image
        assertEquals(ExportFormat.Png, exported.format)
        assertEquals(3000 to 4000, exported.width to exported.height) // full res, not the 2048 proxy
        assertEquals(77, codec.lastQuality)
        assertEquals(ExportFormat.Png, codec.lastFormat)
        assertEquals(listOf<Byte>(1, 2, 3), exported.bytes.toList())
        assertEquals(EditorStatus.Ready, vm.state.value.status)
    }

    @Test
    fun exportHonoursResizeAndMaxOutputEdge() = runTest {
        val codec = FakeCodec()
        val vm = loaded(CanvasImageConfig { sizeLimits = ImageSizeLimits(maxOutputLongEdge = 80) }, codec)
        vm.dispatch(EditorIntent.SetResize(ResizeSpec(400, 200)))
        vm.dispatch(EditorIntent.Export)
        val exported = assertIs<EditorEffect.Exported>(vm.drainEffects().single()).image
        assertEquals(80 to 40, exported.width to exported.height)
    }

    @Test
    fun exportFailureIsRecoverable() = runTest {
        val codec = FakeCodec(encodeFailure = IllegalStateException("disk"))
        val vm = loaded(codec = codec)
        vm.dispatch(EditorIntent.Export)
        assertEquals(EditorStatus.Ready, vm.state.value.status)
        assertIs<CanvasImageError.ExportFailed>(vm.state.value.error)

        codec.encodeFailure = null
        vm.dispatch(EditorIntent.DismissError)
        assertNull(vm.state.value.error)
        vm.dispatch(EditorIntent.Export)
        assertIs<EditorEffect.Exported>(vm.drainEffects().single())
    }

    @Test
    fun exportBeforeLoadDoesNothing() = runTest {
        val vm = viewModel()
        vm.dispatch(EditorIntent.Export)
        assertEquals(EditorStatus.Idle, vm.state.value.status)
        assertTrue(vm.drainEffects().isEmpty())
    }

    @Test
    fun dismissEmitsClose() = runTest {
        val vm = loaded()
        vm.dispatch(EditorIntent.Dismiss)
        assertEquals(EditorEffect.Close, vm.drainEffects().single())
    }

    @Test
    fun repeatedSessionsAreIndependent() = runTest {
        repeat(5) {
            val vm = loaded()
            vm.dispatch(EditorIntent.RotateClockwise)
            vm.dispatch(EditorIntent.Export)
            assertIs<EditorEffect.Exported>(vm.drainEffects().single())
        }
    }
}
