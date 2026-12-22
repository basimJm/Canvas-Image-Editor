package com.gitkmp.canvasimage.internal.editor

import androidx.lifecycle.viewModelScope
import com.gitkmp.canvasimage.CanvasImageConfig
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.EditedImage
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.ExportFormat
import com.gitkmp.canvasimage.internal.engine.CropShape
import com.gitkmp.canvasimage.internal.engine.EditRecipe
import com.gitkmp.canvasimage.internal.engine.FilterSpec
import com.gitkmp.canvasimage.internal.engine.FilterType
import com.gitkmp.canvasimage.internal.engine.GeometryOps
import com.gitkmp.canvasimage.internal.engine.ImageCodec
import com.gitkmp.canvasimage.internal.engine.InsufficientMemoryException
import com.gitkmp.canvasimage.internal.engine.Layer
import com.gitkmp.canvasimage.internal.engine.NormRect
import com.gitkmp.canvasimage.internal.engine.PixelImage
import com.gitkmp.canvasimage.internal.engine.RenderOptions
import com.gitkmp.canvasimage.internal.engine.RenderPipeline
import com.gitkmp.canvasimage.internal.engine.TextRasterizer
import com.gitkmp.canvasimage.internal.engine.with
import com.gitkmp.canvasimage.internal.engine.withId
import com.gitkmp.canvasimage.internal.engine.requiredFeature
import com.gitkmp.canvasimage.internal.mvi.MviViewModel
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Editor state holder. Owns the decoded source pixels (kept out of [EditorState] so state stays cheap
 * to compare) and re-renders the preview from a downscaled proxy whenever the recipe changes.
 * Export re-renders the same recipe from the full-resolution source.
 *
 * @param scope Scope for background work; defaults to the ViewModel scope.
 * @param workDispatcher Dispatcher for decoding, rendering and encoding.
 */
internal class EditorViewModel(
    private val config: CanvasImageConfig,
    private val codec: ImageCodec,
    private val textRasterizer: TextRasterizer? = null,
    scope: CoroutineScope? = null,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<EditorState, EditorIntent, EditorEffect>(EditorState()) {

    private val scope: CoroutineScope = scope ?: viewModelScope

    @Volatile private var source: PixelImage? = null
    @Volatile private var proxy: PixelImage? = null
    private var renderJob: Job? = null

    // ---- reducer ---------------------------------------------------------------------------

    override fun reduce(state: EditorState, intent: EditorIntent): EditorState = when (intent) {
        is EditorIntent.Load -> state.copy(status = EditorStatus.Loading, error = null)
        is EditorIntent.Loaded -> state.copy(
            status = EditorStatus.Ready, sourceWidth = intent.width, sourceHeight = intent.height, isRendering = true,
        )
        is EditorIntent.LoadFailed -> state.copy(status = EditorStatus.Idle, error = intent.error)
        is EditorIntent.Rendered ->
            if (intent.recipe == state.recipe) state.copy(preview = intent.image, isRendering = false) else state
        is EditorIntent.RenderFailed -> state.copy(isRendering = false, error = intent.error)
        EditorIntent.Export -> if (state.status == EditorStatus.Ready) state.copy(status = EditorStatus.Exporting, error = null) else state
        EditorIntent.ExportFinished -> state.copy(status = EditorStatus.Ready)
        is EditorIntent.ExportFailed -> state.copy(status = EditorStatus.Ready, error = intent.error)
        EditorIntent.Dismiss -> state
        EditorIntent.DismissError -> state.copy(error = null)

        is EditorIntent.SelectTool ->
            if (intent.tool == null || config.isEnabled(intent.tool)) state.copy(activeTool = intent.tool) else state
        is EditorIntent.SelectLayer -> state.copy(selectedLayerId = intent.id?.takeIf { id -> state.recipe.layers.any { it.id == id } })

        is EditorIntent.SetCrop -> edit(state, EditorFeature.Crop, intent.commit) {
            it.copy(geometry = it.geometry.copy(crop = intent.rect))
        }
        is EditorIntent.ApplyCrop -> edit(
            state,
            if (intent.shape == CropShape.Rectangle) EditorFeature.Crop else EditorFeature.Shapes,
        ) {
            it.copy(
                geometry = it.geometry.copy(
                    crop = CropMath.viewRectToSource(intent.viewRect, it.geometry),
                    shape = intent.shape,
                ),
            )
        }
        EditorIntent.ResetCrop -> edit(state, null) {
            it.copy(geometry = it.geometry.copy(crop = NormRect.Full, shape = CropShape.Rectangle))
        }
        EditorIntent.RotateClockwise -> rotate(state, 1)
        EditorIntent.RotateCounterClockwise -> rotate(state, 3)
        EditorIntent.FlipHorizontal -> flip(state, horizontal = true)
        EditorIntent.FlipVertical -> flip(state, horizontal = false)
        is EditorIntent.SetResize -> edit(state, EditorFeature.Resize) { it.copy(resize = intent.spec) }

        is EditorIntent.SetAdjustment -> edit(state, EditorFeature.Adjustments, intent.commit) {
            it.copy(adjustments = it.adjustments.with(intent.kind, intent.value))
        }
        EditorIntent.ResetAdjustments -> edit(state, EditorFeature.Adjustments) {
            it.copy(adjustments = EditRecipe().adjustments)
        }

        is EditorIntent.SetFilter -> edit(state, filterFeature(intent.type), intent.commit) {
            it.copy(filters = it.filters.withFilter(intent.type, intent.intensity.coerceIn(0f, 1f)))
        }
        is EditorIntent.SetFilterStack -> edit(state, null) { recipe ->
            recipe.copy(filters = intent.filters.filter { config.isEnabled(filterFeature(it.type)) })
        }
        EditorIntent.ClearFilters -> edit(state, null) { it.copy(filters = emptyList()) }

        is EditorIntent.AddLayer -> addLayer(state, intent)
        is EditorIntent.UpdateLayer -> edit(state, intent.layer.requiredFeature, intent.commit) { recipe ->
            recipe.copy(layers = recipe.layers.map { if (it.id == intent.layer.id) intent.layer else it })
        }
        is EditorIntent.RemoveLayer -> edit(state, null) { recipe -> recipe.copy(layers = recipe.layers.filterNot { it.id == intent.id }) }
            .let { next -> if (next.selectedLayerId == intent.id) next.copy(selectedLayerId = null) else next }
        is EditorIntent.MoveLayer -> edit(state, null) { recipe ->
            val current = recipe.layers.indexOfFirst { it.id == intent.id }
            if (current < 0) recipe else {
                val layers = recipe.layers.toMutableList()
                val moved = layers.removeAt(current)
                layers.add(intent.toIndex.coerceIn(0, layers.size), moved)
                recipe.copy(layers = layers)
            }
        }

        EditorIntent.Undo -> undo(state)
        EditorIntent.Redo -> redo(state)
        EditorIntent.Reset -> reset(state)
    }

    private fun filterFeature(type: FilterType) = if (type == FilterType.Blur) EditorFeature.Blur else EditorFeature.Filters

    private fun List<FilterSpec>.withFilter(type: FilterType, intensity: Float): List<FilterSpec> {
        val without = filterNot { it.type == type }
        if (intensity <= 0f) return without
        val index = indexOfFirst { it.type == type }
        val spec = FilterSpec(type, intensity)
        return if (index < 0) without + spec else without.toMutableList().apply { add(index, spec) }
    }

    /**
     * Applies [transform] to the recipe if [feature] is enabled (null = always) and the editor is ready.
     * With [commit] = false the change is a live preview of an ongoing gesture and is not yet in history.
     */
    private fun edit(
        state: EditorState,
        feature: EditorFeature?,
        commit: Boolean = true,
        transform: (EditRecipe) -> EditRecipe,
    ): EditorState {
        if (state.status != EditorStatus.Ready) return state
        if (feature != null && !config.isEnabled(feature)) return state
        val base = state.gestureBase ?: state.recipe
        val updated = transform(state.recipe)
        return when {
            !commit -> state.copy(recipe = updated, gestureBase = base, isRendering = updated != state.recipe || state.isRendering)
            updated == base -> state.copy(recipe = updated, gestureBase = null, isRendering = updated != state.recipe || state.isRendering)
            else -> state.copy(
                recipe = updated,
                gestureBase = null,
                undoStack = (state.undoStack + base).takeLast(MAX_HISTORY),
                redoStack = emptyList(),
                isRendering = true,
            )
        }
    }

    private fun rotate(state: EditorState, turns: Int) = edit(state, EditorFeature.Rotate) {
        it.copy(geometry = it.geometry.copy(quarterTurns = (it.geometry.quarterTurns + turns) % 4))
    }

    /** Flips as the user sees it: after an odd number of quarter turns the axes are swapped in source space. */
    private fun flip(state: EditorState, horizontal: Boolean) = edit(state, EditorFeature.Flip) {
        val g = it.geometry
        val swapAxes = g.quarterTurns % 2 == 1
        val flipsHorizontalInSource = horizontal != swapAxes
        it.copy(
            geometry = if (flipsHorizontalInSource) g.copy(flipHorizontal = !g.flipHorizontal)
            else g.copy(flipVertical = !g.flipVertical),
        )
    }

    private fun addLayer(state: EditorState, intent: EditorIntent.AddLayer): EditorState {
        val layer = intent.layer.withId(state.nextLayerId)
        val next = edit(state, layer.requiredFeature, intent.commit) { it.copy(layers = it.layers + layer) }
        return if (next.recipe === state.recipe || next.recipe == state.recipe) next
        else next.copy(nextLayerId = state.nextLayerId + 1, selectedLayerId = layer.id)
    }

    private fun undo(state: EditorState): EditorState {
        val previous = state.undoStack.lastOrNull() ?: return state
        return state.copy(
            recipe = previous,
            undoStack = state.undoStack.dropLast(1),
            redoStack = state.redoStack + state.recipe,
            gestureBase = null,
            isRendering = true,
            selectedLayerId = state.selectedLayerId.takeIf { id -> previous.layers.any { it.id == id } },
        )
    }

    private fun redo(state: EditorState): EditorState {
        val next = state.redoStack.lastOrNull() ?: return state
        return state.copy(
            recipe = next,
            redoStack = state.redoStack.dropLast(1),
            undoStack = state.undoStack + state.recipe,
            gestureBase = null,
            isRendering = true,
            selectedLayerId = state.selectedLayerId.takeIf { id -> next.layers.any { it.id == id } },
        )
    }

    /** Resets to the untouched image; the reset itself is undoable. */
    private fun reset(state: EditorState): EditorState {
        if (state.status != EditorStatus.Ready || state.recipe.isIdentity) return state
        return state.copy(
            recipe = EditRecipe(),
            undoStack = (state.undoStack + (state.gestureBase ?: state.recipe)).takeLast(MAX_HISTORY),
            redoStack = emptyList(),
            gestureBase = null,
            selectedLayerId = null,
            isRendering = true,
        )
    }

    // ---- side effects ----------------------------------------------------------------------

    override fun handle(intent: EditorIntent, previous: EditorState, newState: EditorState) {
        when (intent) {
            is EditorIntent.Load -> load(intent.uri)
            EditorIntent.Export -> if (previous.status == EditorStatus.Ready) export(newState.recipe)
            EditorIntent.Dismiss -> emit(EditorEffect.Close)
            is EditorIntent.LoadFailed -> emit(EditorEffect.Failed(intent.error))
            else -> Unit
        }
        val recipeChanged = previous.recipe != newState.recipe
        if (newState.status != EditorStatus.Idle && (recipeChanged || intent is EditorIntent.Loaded)) {
            render(newState.recipe)
        }
    }

    private fun load(uri: String) {
        source = null
        proxy = null
        scope.launch(workDispatcher) {
            try {
                val decoded = codec.decode(uri, config.sizeLimits.maxInputLongEdge)
                source = decoded
                proxy = makeProxy(decoded)
                dispatch(EditorIntent.Loaded(decoded.width, decoded.height))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                dispatch(EditorIntent.LoadFailed(e.toLoadError()))
            }
        }
    }

    private fun makeProxy(full: PixelImage): PixelImage {
        if (full.longEdge <= PREVIEW_LONG_EDGE) return full
        val scale = PREVIEW_LONG_EDGE.toFloat() / full.longEdge
        return GeometryOps.resize(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1))
    }

    /** Cancels any in-flight preview render and starts one for [recipe]; stale results are dropped by the reducer. */
    private fun render(recipe: EditRecipe) {
        val image = proxy ?: return
        renderJob?.cancel()
        renderJob = scope.launch(workDispatcher) {
            try {
                val rendered = RenderPipeline.render(image, recipe, RenderOptions(textRasterizer = textRasterizer))
                dispatch(EditorIntent.Rendered(recipe, rendered))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                dispatch(EditorIntent.RenderFailed(e.toExportError()))
            }
        }
    }

    private fun export(recipe: EditRecipe) {
        val full = source
        scope.launch(workDispatcher) {
            try {
                checkNotNull(full) { "No source image loaded" }
                val rendered = RenderPipeline.render(
                    full, recipe,
                    RenderOptions(
                        applyResize = true,
                        maxLongEdge = config.sizeLimits.maxOutputLongEdge,
                        textRasterizer = textRasterizer,
                    ),
                )
                // A shaped cut-out has transparent corners, which JPEG cannot store.
                val format = if (recipe.geometry.shape != CropShape.Rectangle) ExportFormat.Png else config.export.format
                val bytes = codec.encode(rendered, format, config.export.quality)
                dispatch(EditorIntent.ExportFinished)
                emit(EditorEffect.Exported(EditedImage(bytes, format, rendered.width, rendered.height)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                dispatch(EditorIntent.ExportFailed(e.toExportError()))
            }
        }
    }

    private fun Throwable.isOutOfMemory(): Boolean =
        this is InsufficientMemoryException || this::class.simpleName == "OutOfMemoryError"

    private fun Throwable.toLoadError(): CanvasImageError =
        if (isOutOfMemory()) CanvasImageError.OutOfMemory(this) else CanvasImageError.DecodeFailed(this)

    private fun Throwable.toExportError(): CanvasImageError =
        if (isOutOfMemory()) CanvasImageError.OutOfMemory(this) else CanvasImageError.ExportFailed(this)

    private companion object {
        const val PREVIEW_LONG_EDGE = 2048
        const val MAX_HISTORY = 100
    }
}
