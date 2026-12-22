package com.gitkmp.canvasimage.internal.editor

import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.EditedImage
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.internal.engine.AdjustmentKind
import com.gitkmp.canvasimage.internal.engine.CropShape
import com.gitkmp.canvasimage.internal.engine.EditRecipe
import com.gitkmp.canvasimage.internal.engine.FilterSpec
import com.gitkmp.canvasimage.internal.engine.FilterType
import com.gitkmp.canvasimage.internal.engine.Layer
import com.gitkmp.canvasimage.internal.engine.NormRect
import com.gitkmp.canvasimage.internal.engine.PixelImage
import com.gitkmp.canvasimage.internal.engine.ResizeSpec

internal enum class EditorStatus { Idle, Loading, Ready, Exporting }

/**
 * Single source of truth for the editor screen.
 *
 * [recipe] is the live edit; [undoStack]/[redoStack] hold earlier recipes (cheap: recipes are immutable
 * and share structure). [gestureBase] is set while a continuous gesture (slider drag, brush stroke)
 * is in progress so that the whole gesture becomes a single undo step.
 */
internal data class EditorState(
    val status: EditorStatus = EditorStatus.Idle,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val recipe: EditRecipe = EditRecipe(),
    val preview: PixelImage? = null,
    val isRendering: Boolean = false,
    val activeTool: EditorFeature? = null,
    val selectedLayerId: Long? = null,
    val undoStack: List<EditRecipe> = emptyList(),
    val redoStack: List<EditRecipe> = emptyList(),
    val gestureBase: EditRecipe? = null,
    val nextLayerId: Long = 1L,
    val error: CanvasImageError? = null,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val hasChanges: Boolean get() = !recipe.isIdentity
}

internal sealed interface EditorIntent {
    // Lifecycle
    data class Load(val uri: String) : EditorIntent
    data object Export : EditorIntent
    data object Dismiss : EditorIntent
    data object DismissError : EditorIntent

    // Tools and selection
    data class SelectTool(val tool: EditorFeature?) : EditorIntent
    data class SelectLayer(val id: Long?) : EditorIntent

    // Geometry
    data class SetCrop(val rect: NormRect, val commit: Boolean = true) : EditorIntent
    /** Crops to [viewRect] (relative to the image as currently displayed) and cuts it to [shape], as one undo step. */
    data class ApplyCrop(val viewRect: NormRect, val shape: CropShape) : EditorIntent
    data object ResetCrop : EditorIntent
    data object RotateClockwise : EditorIntent
    data object RotateCounterClockwise : EditorIntent
    data object FlipHorizontal : EditorIntent
    data object FlipVertical : EditorIntent
    data class SetResize(val spec: ResizeSpec?) : EditorIntent

    // Color
    data class SetAdjustment(val kind: AdjustmentKind, val value: Float, val commit: Boolean = true) : EditorIntent
    data object ResetAdjustments : EditorIntent

    // Filters. A zero intensity removes the filter; the stack order is the application order.
    data class SetFilter(val type: FilterType, val intensity: Float, val commit: Boolean = true) : EditorIntent
    data class SetFilterStack(val filters: List<FilterSpec>) : EditorIntent
    data object ClearFilters : EditorIntent

    // Layers. [AddLayer] ignores the layer's id and assigns a fresh one.
    data class AddLayer(val layer: Layer, val commit: Boolean = true) : EditorIntent
    data class UpdateLayer(val layer: Layer, val commit: Boolean = true) : EditorIntent
    data class RemoveLayer(val id: Long) : EditorIntent
    data class MoveLayer(val id: Long, val toIndex: Int) : EditorIntent

    // History
    data object Undo : EditorIntent
    data object Redo : EditorIntent
    data object Reset : EditorIntent

    // Results of asynchronous work, dispatched by the ViewModel itself.
    data class Loaded(val width: Int, val height: Int) : EditorIntent
    data class LoadFailed(val error: CanvasImageError) : EditorIntent
    data class Rendered(val recipe: EditRecipe, val image: PixelImage) : EditorIntent
    data class RenderFailed(val error: CanvasImageError) : EditorIntent
    data object ExportFinished : EditorIntent
    data class ExportFailed(val error: CanvasImageError) : EditorIntent
}

internal sealed interface EditorEffect {
    data class Exported(val image: EditedImage) : EditorEffect
    /** Unrecoverable (e.g. the source cannot be decoded); the host should be told and the editor closed. */
    data class Failed(val error: CanvasImageError) : EditorEffect
    data object Close : EditorEffect
}
