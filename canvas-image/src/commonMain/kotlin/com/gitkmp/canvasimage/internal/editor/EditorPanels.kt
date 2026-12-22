package com.gitkmp.canvasimage.internal.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gitkmp.canvasimage.CanvasImageConfig
import com.gitkmp.canvasimage.CropAspectRatio
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.internal.engine.AdjustmentKind
import com.gitkmp.canvasimage.internal.engine.Adjustments
import com.gitkmp.canvasimage.internal.engine.CropShape
import com.gitkmp.canvasimage.internal.engine.FilterType
import com.gitkmp.canvasimage.internal.engine.GeometryOps
import com.gitkmp.canvasimage.internal.engine.ImageLayer
import com.gitkmp.canvasimage.internal.engine.Layer
import com.gitkmp.canvasimage.internal.engine.NormPoint
import com.gitkmp.canvasimage.internal.engine.ResizeSpec
import com.gitkmp.canvasimage.internal.engine.ShapeKind
import com.gitkmp.canvasimage.internal.engine.ShapeLayer
import com.gitkmp.canvasimage.internal.engine.StrokeLayer
import com.gitkmp.canvasimage.internal.engine.TextAlignment
import com.gitkmp.canvasimage.internal.engine.TextLayer
import com.gitkmp.canvasimage.internal.ui.Glyph
import com.gitkmp.canvasimage.internal.ui.GlyphIcon
import com.gitkmp.canvasimage.internal.ui.IconBtn
import com.gitkmp.canvasimage.internal.ui.LabeledSlider
import com.gitkmp.canvasimage.internal.ui.Pill
import com.gitkmp.canvasimage.internal.ui.PrimaryButton
import com.gitkmp.canvasimage.internal.ui.SecondaryButton
import kotlin.math.roundToInt

@Composable
internal fun ToolPanel(
    state: EditorState,
    config: CanvasImageConfig,
    brush: BrushStyle,
    onBrush: (BrushStyle) -> Unit,
    onIntent: (EditorIntent) -> Unit,
    cropShape: CropShape,
    onCropShape: (CropShape) -> Unit,
    cropRatio: CropAspectRatio,
    onCropRatio: (CropAspectRatio) -> Unit,
    cropController: CropController,
) {
    val tool = state.activeTool ?: return
    Column(
        Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (tool) {
            EditorFeature.Crop -> CropPanel(state, config, cropRatio, onCropRatio, cropController, onIntent)
            EditorFeature.Shapes -> ShapePanel(cropShape, onCropShape, cropController, onIntent)
            EditorFeature.Rotate -> ActionRow(
                Glyph.Rotate to EditorStrings.RotateLeft to { onIntent(EditorIntent.RotateCounterClockwise) },
                Glyph.Rotate to EditorStrings.RotateRight to { onIntent(EditorIntent.RotateClockwise) },
            )
            EditorFeature.Flip -> ActionRow(
                Glyph.Flip to EditorStrings.FlipHorizontal to { onIntent(EditorIntent.FlipHorizontal) },
                Glyph.Flip to EditorStrings.FlipVertical to { onIntent(EditorIntent.FlipVertical) },
            )
            EditorFeature.Resize -> ResizePanel(state, onIntent)
            EditorFeature.Adjustments -> AdjustPanel(state, onIntent)
            EditorFeature.Filters -> FilterPanel(
                state, onIntent,
                FilterType.entries.filter { it != FilterType.Blur || config.isEnabled(EditorFeature.Blur) },
            )
            EditorFeature.Blur -> FilterPanel(state, onIntent, listOf(FilterType.Blur))
            EditorFeature.Drawing -> {
                ColorRow(brush.color) { onBrush(brush.copy(color = it, erase = false)) }
                LabeledSlider(EditorStrings.Brush, brush.width, 0.004f..0.06f, onChange = { onBrush(brush.copy(width = it)) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(EditorStrings.Eraser, brush.erase, { onBrush(brush.copy(erase = !brush.erase)) })
                }
                LayersBar(state, onIntent)
            }
            EditorFeature.Text -> {
                TextPanel(state, brush, onBrush, onIntent)
                LayersBar(state, onIntent)
            }
            EditorFeature.Stickers -> {
                MarksPanel(brush, onBrush, onIntent)
                LayersBar(state, onIntent)
            }
            EditorFeature.ImageOverlays -> Unit
        }
        Box(Modifier.size(2.dp))
    }
}

@Composable
private fun ActionRow(vararg actions: Pair<Pair<Glyph, String>, () -> Unit>) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEach { (meta, action) ->
            SecondaryButton(meta.second, action)
        }
    }
}

@Composable
private fun ColorRow(selected: Int, onPick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        items(Palette) { argb ->
            val isSelected = argb == selected
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Color(argb))
                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) scheme.primary else scheme.outline, CircleShape)
                    .clickable { onPick(argb) }
                    .semantics {
                        contentDescription = "${EditorStrings.Color} #${(argb and 0xFFFFFF).toString(16).padStart(6, '0')}"
                        this.selected = isSelected
                    },
            )
        }
    }
}

// crop / shapes / resize --------------------------------------------------------------------

@Composable
private fun CropPanel(
    state: EditorState,
    config: CanvasImageConfig,
    ratio: CropAspectRatio,
    onRatio: (CropAspectRatio) -> Unit,
    controller: CropController,
    onIntent: (EditorIntent) -> Unit,
) {
    Hint(if (ratio == CropAspectRatio.Freeform) EditorStrings.FreeformHint else EditorStrings.CropHint)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(config.crop.availableRatios) { r -> Pill(ratioLabel(r), r == ratio, { onRatio(r) }) }
    }
    CropActions(state, CropShape.Rectangle, controller, onIntent)
}

@Composable
private fun ShapePanel(
    shape: CropShape,
    onShape: (CropShape) -> Unit,
    controller: CropController,
    onIntent: (EditorIntent) -> Unit,
) {
    Hint(EditorStrings.ShapeHint)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(CropShape.entries.filter { it != CropShape.Rectangle }) { s ->
            ShapeChip(s, s == shape) { onShape(s) }
        }
    }
    CropActions(null, shape, controller, onIntent)
}

@Composable
private fun CropActions(state: EditorState?, shape: CropShape, controller: CropController, onIntent: (EditorIntent) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        SecondaryButton(EditorStrings.ResetCrop, { onIntent(EditorIntent.ResetCrop) })
        PrimaryButton(
            EditorStrings.Apply,
            {
                onIntent(EditorIntent.ApplyCrop(controller.viewRect, shape))
                onIntent(EditorIntent.SelectTool(null))
            },
            Modifier.testTag(EditorTags.CropApply),
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ShapeChip(shape: CropShape, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val outline = remember(shape) { shape.outline() }
    Box(
        Modifier.size(56.dp).clip(MaterialTheme.shapes.medium)
            .background(if (selected) scheme.primary else scheme.surfaceVariant)
            .clickable(onClick = onClick)
            .semantics { contentDescription = shape.name; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (selected) scheme.onPrimary else scheme.onSurface
        Canvas(Modifier.size(28.dp)) {
            val path = Path().apply {
                outline?.forEachIndexed { i, p ->
                    val x = p.x * size.width
                    val y = p.y * size.height
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            drawPath(path, tint, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

private fun ratioLabel(r: CropAspectRatio) = when (r) {
    CropAspectRatio.Freeform -> EditorStrings.CropFreeform
    CropAspectRatio.Original -> EditorStrings.CropOriginal
    is CropAspectRatio.Fixed -> "${r.width}:${r.height}"
}

@Composable
private fun ResizePanel(state: EditorState, onIntent: (EditorIntent) -> Unit) {
    val (w, h) = GeometryOps.outputSize(state.sourceWidth, state.sourceHeight, state.recipe.geometry)
    val current = state.recipe.resize
    val currentPercent = if (current == null) 100 else (current.width * 100f / w).roundToInt()
    Hint("Output: ${current?.width ?: w} × ${current?.height ?: h} px")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(listOf(100, 75, 50, 25)) { percent ->
            Pill("$percent%", percent == currentPercent, {
                onIntent(
                    EditorIntent.SetResize(
                        if (percent == 100) null
                        else ResizeSpec((w * percent / 100).coerceAtLeast(1), (h * percent / 100).coerceAtLeast(1)),
                    ),
                )
            })
        }
    }
}

// adjustments / filters --------------------------------------------------------------------

private fun Adjustments.valueOf(kind: AdjustmentKind) = when (kind) {
    AdjustmentKind.Brightness -> brightness
    AdjustmentKind.Contrast -> contrast
    AdjustmentKind.Saturation -> saturation
    AdjustmentKind.Exposure -> exposure
    AdjustmentKind.Temperature -> temperature
    AdjustmentKind.Tint -> tint
    AdjustmentKind.Highlights -> highlights
    AdjustmentKind.Shadows -> shadows
    AdjustmentKind.Sharpness -> sharpness
}

@Composable
private fun AdjustPanel(state: EditorState, onIntent: (EditorIntent) -> Unit) {
    var kind by remember { mutableStateOf(AdjustmentKind.Brightness) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(AdjustmentKind.entries) { k ->
            val changed = state.recipe.adjustments.valueOf(k) != 0f
            Pill(if (changed) "${k.label} •" else k.label, k == kind, { kind = k })
        }
    }
    val value = state.recipe.adjustments.valueOf(kind)
    LabeledSlider(
        label = kind.label, value = value,
        range = if (kind == AdjustmentKind.Sharpness) 0f..1f else -1f..1f,
        onChange = { onIntent(EditorIntent.SetAdjustment(kind, it, commit = false)) },
        onFinished = { onIntent(EditorIntent.SetAdjustment(kind, value, commit = true)) },
    )
    Row { SecondaryButton("Reset adjustments", { onIntent(EditorIntent.ResetAdjustments) }) }
}

@Composable
private fun FilterPanel(state: EditorState, onIntent: (EditorIntent) -> Unit, types: List<FilterType>) {
    var type by remember(types) { mutableStateOf(types.first()) }
    if (types.size > 1) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(types) { t ->
                val active = state.recipe.filters.any { it.type == t }
                Pill(if (active) "${t.label} •" else t.label, t == type, {
                    type = t
                    // Selecting an inactive filter applies it right away at full strength.
                    if (!active) onIntent(EditorIntent.SetFilter(t, 1f, commit = true))
                })
            }
        }
    }
    val value = state.recipe.filters.firstOrNull { it.type == type }?.intensity ?: 0f
    LabeledSlider(
        label = type.label, value = value, range = 0f..1f,
        onChange = { onIntent(EditorIntent.SetFilter(type, it, commit = false)) },
        onFinished = { onIntent(EditorIntent.SetFilter(type, value, commit = true)) },
    )
    Row { SecondaryButton("Clear filters", { onIntent(EditorIntent.ClearFilters) }) }
}

// text / marks / layers --------------------------------------------------------------------

@Composable
private fun TextPanel(state: EditorState, brush: BrushStyle, onBrush: (BrushStyle) -> Unit, onIntent: (EditorIntent) -> Unit) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(0.08f) }
    var bold by remember { mutableStateOf(false) }
    var alignment by remember { mutableStateOf(TextAlignment.Center) }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, label = { Text(EditorStrings.TextHint) },
        modifier = Modifier.fillMaxWidth(), singleLine = false, shape = MaterialTheme.shapes.medium,
    )
    ColorRow(brush.color) { onBrush(brush.copy(color = it)) }
    LabeledSlider(EditorStrings.TextSize, size, 0.03f..0.2f, { size = it })
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Pill(EditorStrings.Bold, bold, { bold = !bold }) }
        items(TextAlignment.entries) { Pill(it.label, alignment == it, { alignment = it }) }
    }
    PrimaryButton(
        EditorStrings.AddText,
        {
            onIntent(EditorIntent.AddLayer(TextLayer(0, text, NormPoint(0.5f, 0.5f), size, brush.color, alignment, bold)))
            text = ""
        },
        enabled = text.isNotBlank(),
    )
    if (state.selectedLayerId != null) Hint(EditorStrings.DragHint)
}

@Composable
private fun MarksPanel(brush: BrushStyle, onBrush: (BrushStyle) -> Unit, onIntent: (EditorIntent) -> Unit) {
    var filled by remember { mutableStateOf(false) }
    ColorRow(brush.color) { onBrush(brush.copy(color = it)) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Pill("Filled", filled, { filled = !filled }) }
        items(ShapeKind.entries) { kind ->
            Pill(kind.label, false, {
                val line = kind == ShapeKind.Line || kind == ShapeKind.Arrow
                val start = if (line) NormPoint(0.2f, 0.5f) else NormPoint(0.3f, 0.35f)
                val end = if (line) NormPoint(0.8f, 0.5f) else NormPoint(0.7f, 0.65f)
                onIntent(EditorIntent.AddLayer(ShapeLayer(0, kind, start, end, brush.color, 0.012f, filled && !line)))
            })
        }
    }
    Hint(EditorStrings.DragHint)
}

private fun Layer.label() = when (this) {
    is StrokeLayer -> if (erase) "Eraser" else "Stroke"
    is ShapeLayer -> kind.name
    is TextLayer -> "Text"
    is ImageLayer -> "Image"
}

@Composable
private fun LayersBar(state: EditorState, onIntent: (EditorIntent) -> Unit) {
    val layers = state.recipe.layers
    if (layers.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlyphIcon(Glyph.Layers, MaterialTheme.colorScheme.onSurfaceVariant)
        Text(EditorStrings.Layers, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(layers.asReversed(), key = { it.id }) { layer ->
            Pill(
                "${layer.id} · ${layer.label()}${if (layer.visible) "" else " (hidden)"}",
                layer.id == state.selectedLayerId,
                { onIntent(EditorIntent.SelectLayer(layer.id)) },
            )
        }
    }
    val selected = layers.firstOrNull { it.id == state.selectedLayerId } ?: return
    val index = layers.indexOf(selected)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconBtn(Glyph.Trash, EditorStrings.DeleteLayer, { onIntent(EditorIntent.RemoveLayer(selected.id)) }, tint = MaterialTheme.colorScheme.error)
        IconBtn(
            if (selected.visible) Glyph.Eye else Glyph.EyeOff,
            if (selected.visible) EditorStrings.HideLayer else EditorStrings.ShowLayer,
            { onIntent(EditorIntent.UpdateLayer(selected.withVisible(!selected.visible))) },
        )
        IconBtn(Glyph.Up, EditorStrings.LayerUp, { onIntent(EditorIntent.MoveLayer(selected.id, index + 1)) }, enabled = index < layers.lastIndex)
        IconBtn(Glyph.Down, EditorStrings.LayerDown, { onIntent(EditorIntent.MoveLayer(selected.id, index - 1)) }, enabled = index > 0)
    }
}
