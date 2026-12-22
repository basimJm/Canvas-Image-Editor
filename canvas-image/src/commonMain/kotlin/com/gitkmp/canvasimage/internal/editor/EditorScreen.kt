package com.gitkmp.canvasimage.internal.editor

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gitkmp.canvasimage.CanvasImageConfig
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.CropAspectRatio
import com.gitkmp.canvasimage.EditedImage
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.internal.engine.CropShape
import com.gitkmp.canvasimage.internal.engine.NormRect
import com.gitkmp.canvasimage.internal.engine.ImageLayer
import com.gitkmp.canvasimage.internal.engine.Layer
import com.gitkmp.canvasimage.internal.engine.NormPoint
import com.gitkmp.canvasimage.internal.engine.ShapeLayer
import com.gitkmp.canvasimage.internal.engine.StrokeLayer
import com.gitkmp.canvasimage.internal.engine.TextLayer
import com.gitkmp.canvasimage.internal.engine.rememberImageCodec
import com.gitkmp.canvasimage.internal.engine.toImageBitmap
import com.gitkmp.canvasimage.internal.ui.Glyph
import com.gitkmp.canvasimage.internal.ui.GlyphIcon
import com.gitkmp.canvasimage.internal.ui.IconBtn
import com.gitkmp.canvasimage.internal.ui.PrimaryButton

internal object EditorTags {
    const val Save = "canvasimage.editor.save"
    const val Cancel = "canvasimage.editor.cancel"
    const val Undo = "canvasimage.editor.undo"
    const val Redo = "canvasimage.editor.redo"
    const val Reset = "canvasimage.editor.reset"
    const val Preview = "canvasimage.editor.preview"
    const val Busy = "canvasimage.editor.busy"
    const val Error = "canvasimage.editor.error"
    const val CropApply = "canvasimage.editor.crop.apply"
    fun tool(feature: EditorFeature) = "canvasimage.editor.tool.${feature.name}"
}

/** Editor step: binds the MVI [EditorViewModel] for one image to [EditorContent]. */
@Composable
internal fun EditorScreen(
    uri: String,
    sessionKey: String,
    config: CanvasImageConfig,
    onExported: (EditedImage) -> Unit,
    onFailed: (CanvasImageError) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val codec = rememberImageCodec()
    val textRasterizer = rememberTextRasterizer()
    val viewModel = viewModel<EditorViewModel>(
        key = "editor:$sessionKey:$uri",
        factory = viewModelFactory { initializer { EditorViewModel(config, codec, textRasterizer) } },
    )
    val state by viewModel.state.collectAsState()
    val currentOnExported by rememberUpdatedState(onExported)
    val currentOnFailed by rememberUpdatedState(onFailed)
    val currentOnClose by rememberUpdatedState(onClose)

    LaunchedEffect(viewModel) {
        // The ViewModel survives configuration changes, so only load once.
        if (viewModel.state.value.status == EditorStatus.Idle && viewModel.state.value.error == null) {
            viewModel.dispatch(EditorIntent.Load(uri))
        }
        viewModel.effects.collect { effect ->
            when (effect) {
                is EditorEffect.Exported -> currentOnExported(effect.image)
                is EditorEffect.Failed -> currentOnFailed(effect.error)
                EditorEffect.Close -> currentOnClose()
            }
        }
    }

    EditorContent(state, config, viewModel::dispatch, modifier)
}

internal val Palette = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFF5A5F, 0xFFFFA23A, 0xFFFFD84D, 0xFF4ADE80, 0xFF3DD6F5, 0xFF6C8CFF, 0xFFC17CFF, 0xFFFF7ACB,
).map { it.toInt() }

internal data class BrushStyle(val color: Int = Palette[2], val width: Float = 0.015f, val erase: Boolean = false)

private val CropTools = setOf(EditorFeature.Crop, EditorFeature.Shapes)

@Composable
internal fun EditorContent(
    state: EditorState,
    config: CanvasImageConfig,
    onIntent: (EditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var brush by remember { mutableStateOf(BrushStyle()) }
    val tools = remember(config) { availableTools(config) }
    val ready = state.status == EditorStatus.Ready || state.status == EditorStatus.Exporting

    // Crop/shape selection lives here so the workspace (frame) and panel (choices, Apply) share it.
    val cropController = remember { CropController() }
    val activeTool = state.activeTool
    var cropShape by remember(activeTool) {
        mutableStateOf(if (activeTool == EditorFeature.Shapes) CropShape.Circle else CropShape.Rectangle)
    }
    var cropRatio by remember(activeTool, config) { mutableStateOf<CropAspectRatio>(config.crop.defaultRatio) }

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(state, onIntent) {
                // A crop/shape still being framed is committed first so Save never drops it.
                if (activeTool in CropTools && (cropController.viewRect != NormRect.Full || cropShape != CropShape.Rectangle)) {
                    onIntent(EditorIntent.ApplyCrop(cropController.viewRect, cropShape))
                }
                onIntent(EditorIntent.Export)
            }
            Workspace(
                state, brush, onIntent,
                cropShape, cropRatio, cropController,
                Modifier.weight(1f).fillMaxWidth(),
            )
            if (ready) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.animateContentSize()) {
                        ToolPanel(
                            state, config, brush, { brush = it }, onIntent,
                            cropShape, { cropShape = it }, cropRatio, { cropRatio = it }, cropController,
                        )
                        ToolBar(tools, state.activeTool, onIntent)
                    }
                }
            }
        }
    }
}

private fun availableTools(config: CanvasImageConfig): List<EditorFeature> = buildList {
    val ordered = listOf(
        EditorFeature.Crop, EditorFeature.Shapes, EditorFeature.Rotate, EditorFeature.Flip, EditorFeature.Resize,
        EditorFeature.Adjustments, EditorFeature.Filters, EditorFeature.Blur,
        EditorFeature.Drawing, EditorFeature.Text, EditorFeature.Stickers,
    )
    for (f in ordered) {
        // Blur is a filter; when general filters are on it lives in the Filters panel.
        if (f == EditorFeature.Blur && config.isEnabled(EditorFeature.Filters)) continue
        if (config.isEnabled(f)) add(f)
    }
}

private fun toolLabel(f: EditorFeature) = when (f) {
    EditorFeature.Crop -> EditorStrings.ToolCrop
    EditorFeature.Shapes -> EditorStrings.ToolShapes
    EditorFeature.Rotate -> EditorStrings.ToolRotate
    EditorFeature.Flip -> EditorStrings.ToolFlip
    EditorFeature.Resize -> EditorStrings.ToolResize
    EditorFeature.Adjustments -> EditorStrings.ToolAdjust
    EditorFeature.Filters -> EditorStrings.ToolFilters
    EditorFeature.Blur -> EditorStrings.ToolBlur
    EditorFeature.Drawing -> EditorStrings.ToolDraw
    EditorFeature.Text -> EditorStrings.ToolText
    EditorFeature.Stickers -> EditorStrings.ToolMarks
    EditorFeature.ImageOverlays -> "Overlay"
}

private fun toolGlyph(f: EditorFeature) = when (f) {
    EditorFeature.Crop -> Glyph.Crop
    EditorFeature.Shapes -> Glyph.Shapes
    EditorFeature.Rotate -> Glyph.Rotate
    EditorFeature.Flip -> Glyph.Flip
    EditorFeature.Resize -> Glyph.Resize
    EditorFeature.Adjustments -> Glyph.Adjust
    EditorFeature.Filters -> Glyph.Filters
    EditorFeature.Blur -> Glyph.Blur
    EditorFeature.Drawing -> Glyph.Draw
    EditorFeature.Text -> Glyph.Text
    EditorFeature.Stickers -> Glyph.Stickers
    EditorFeature.ImageOverlays -> Glyph.Layers
}

// ---- top bar --------------------------------------------------------------------------------

@Composable
private fun TopBar(state: EditorState, onIntent: (EditorIntent) -> Unit, onSave: () -> Unit) {
    val ready = state.status == EditorStatus.Ready
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn(
            Glyph.Close, EditorStrings.Cancel, { onIntent(EditorIntent.Dismiss) },
            Modifier.testTag(EditorTags.Cancel),
            background = MaterialTheme.colorScheme.surfaceVariant,
        )
        Box(Modifier.weight(1f))
        IconBtn(Glyph.Undo, EditorStrings.Undo, { onIntent(EditorIntent.Undo) }, Modifier.testTag(EditorTags.Undo), enabled = ready && state.canUndo)
        IconBtn(Glyph.Redo, EditorStrings.Redo, { onIntent(EditorIntent.Redo) }, Modifier.testTag(EditorTags.Redo), enabled = ready && state.canRedo)
        IconBtn(Glyph.Reset, EditorStrings.Reset, { onIntent(EditorIntent.Reset) }, Modifier.testTag(EditorTags.Reset), enabled = ready && state.hasChanges)
        Box(Modifier.width(8.dp))
        PrimaryButton(EditorStrings.Save, onSave, Modifier.testTag(EditorTags.Save), enabled = ready)
    }
}

// ---- workspace ------------------------------------------------------------------------------

@Composable
private fun Workspace(
    state: EditorState,
    brush: BrushStyle,
    onIntent: (EditorIntent) -> Unit,
    cropShape: CropShape,
    cropRatio: CropAspectRatio,
    cropController: CropController,
    modifier: Modifier,
) {
    val canvasColor = com.gitkmp.canvasimage.internal.ui.LocalCanvasTheme.current.colors.canvas
    Box(
        modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large).background(canvasColor),
        contentAlignment = Alignment.Center,
    ) {
        val preview = state.preview
        if (preview != null) {
            val bitmap = remember(preview) { preview.toImageBitmap() }
            if (state.activeTool in CropTools && state.status == EditorStatus.Ready) {
                CropWorkspace(
                    bitmap, cropShape, cropRatio, cropController,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag(EditorTags.Preview),
                )
            } else {
                Box(
                    Modifier
                        .padding(12.dp)
                        .aspectRatio(preview.width.toFloat() / preview.height)
                        .testTag(EditorTags.Preview)
                        .layerGestures(state, brush, onIntent),
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = EditorStrings.Preview,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (state.status == EditorStatus.Loading) {
            CircularProgressIndicator(Modifier.semantics { contentDescription = EditorStrings.Loading }, color = MaterialTheme.colorScheme.primary)
        }
        if (state.isRendering && preview != null) {
            LinearProgressIndicator(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .semantics { contentDescription = EditorStrings.Rendering },
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent,
            )
        }
        state.error?.let { error ->
            Surface(
                Modifier.align(Alignment.TopCenter).padding(12.dp).testTag(EditorTags.Error),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(errorMessage(error), color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f, fill = false))
                    IconBtn(Glyph.Close, EditorStrings.Dismiss, { onIntent(EditorIntent.DismissError) }, tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
        if (state.status == EditorStatus.Exporting) {
            Box(
                Modifier.fillMaxSize().background(Color(0xAA000000))
                    .pointerInput(Unit) { detectDragGestures { _, _ -> } } // swallow input while saving
                    .testTag(EditorTags.Busy),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Text(EditorStrings.Exporting, color = Color.White)
                }
            }
        }
    }
}

private fun errorMessage(error: CanvasImageError) = when (error) {
    is CanvasImageError.DecodeFailed -> EditorStrings.ErrorDecode
    is CanvasImageError.ExportFailed -> EditorStrings.ErrorExport
    is CanvasImageError.OutOfMemory -> EditorStrings.ErrorMemory
    else -> EditorStrings.ErrorGeneric
}

/** Drawing and layer-dragging gestures, in coordinates normalized to the displayed image. */
@Composable
private fun Modifier.layerGestures(state: EditorState, brush: BrushStyle, onIntent: (EditorIntent) -> Unit): Modifier {
    val latestState by rememberUpdatedState(state)
    val latestBrush by rememberUpdatedState(brush)
    val latestIntent by rememberUpdatedState(onIntent)
    return pointerInput(state.activeTool) {
        fun norm(o: Offset) = NormPoint((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
        when (state.activeTool) {
            EditorFeature.Drawing -> {
                var stroke: StrokeLayer? = null
                detectDragGestures(
                    onDragStart = { start ->
                        val b = latestBrush
                        val s = StrokeLayer(latestState.nextLayerId, listOf(norm(start)), b.color, b.width, b.erase)
                        stroke = s
                        latestIntent(EditorIntent.AddLayer(s, commit = false))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        stroke = stroke?.let { it.copy(points = it.points + norm(change.position)) }
                            ?.also { latestIntent(EditorIntent.UpdateLayer(it, commit = false)) }
                    },
                    onDragEnd = { stroke?.let { latestIntent(EditorIntent.UpdateLayer(it, commit = true)) }; stroke = null },
                    onDragCancel = { stroke?.let { latestIntent(EditorIntent.UpdateLayer(it, commit = true)) }; stroke = null },
                )
            }
            EditorFeature.Text, EditorFeature.Stickers -> {
                var moving: Layer? = null
                detectDragGestures(
                    onDragStart = {
                        val s = latestState
                        moving = s.recipe.layers.firstOrNull { it.id == s.selectedLayerId }
                    },
                    onDrag = { change, delta ->
                        change.consume()
                        moving = moving?.translated(delta.x / size.width, delta.y / size.height)
                            ?.also { latestIntent(EditorIntent.UpdateLayer(it, commit = false)) }
                    },
                    onDragEnd = { moving?.let { latestIntent(EditorIntent.UpdateLayer(it, commit = true)) }; moving = null },
                    onDragCancel = { moving?.let { latestIntent(EditorIntent.UpdateLayer(it, commit = true)) }; moving = null },
                )
            }
            else -> Unit
        }
    }
}

internal fun Layer.translated(dx: Float, dy: Float): Layer = when (this) {
    is ShapeLayer -> copy(
        start = NormPoint(start.x + dx, start.y + dy),
        end = NormPoint(end.x + dx, end.y + dy),
    )
    is TextLayer -> copy(center = NormPoint(center.x + dx, center.y + dy))
    is ImageLayer -> copy(center = NormPoint(center.x + dx, center.y + dy))
    is StrokeLayer -> this
}

// ---- tool bar -------------------------------------------------------------------------------

@Composable
private fun ToolBar(tools: List<EditorFeature>, active: EditorFeature?, onIntent: (EditorIntent) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(tools) { tool ->
            val selected = tool == active
            Column(
                Modifier
                    .width(68.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Tab) { onIntent(EditorIntent.SelectTool(if (selected) null else tool)) }
                    .padding(vertical = 8.dp)
                    .testTag(EditorTags.tool(tool))
                    .semantics { this.selected = selected },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier.clip(MaterialTheme.shapes.large)
                        .background(if (selected) scheme.primary else Color.Transparent)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    GlyphIcon(toolGlyph(tool), if (selected) scheme.onPrimary else scheme.onSurfaceVariant)
                }
                Text(
                    toolLabel(tool),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
