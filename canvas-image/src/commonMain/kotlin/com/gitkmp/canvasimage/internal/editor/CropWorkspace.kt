package com.gitkmp.canvasimage.internal.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gitkmp.canvasimage.CropAspectRatio
import com.gitkmp.canvasimage.internal.engine.CropShape
import com.gitkmp.canvasimage.internal.engine.NormRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Hands the region chosen in [CropWorkspace] to the surrounding panel, which owns the Apply button. */
internal class CropController {
    /** Chosen region relative to the displayed image. */
    var viewRect: NormRect = NormRect.Full
}

/**
 * Crop and shape editor. With a fixed frame aspect (every shape except rectangles and freeform) the
 * image is dragged and pinch-zoomed underneath the frame and only what is inside is kept; with a
 * freeform rectangle the frame corners are dragged instead.
 */
@Composable
internal fun CropWorkspace(
    bitmap: ImageBitmap,
    shape: CropShape,
    ratio: CropAspectRatio,
    controller: CropController,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pad = with(density) { 24.dp.toPx() }
    val touchRadius = with(density) { 36.dp.toPx() }
    val minFrame = with(density) { 56.dp.toPx() }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val iw = bitmap.width.toFloat()
    val ih = bitmap.height.toFloat()
    val frameAspect: Float? = shape.aspect ?: when (ratio) {
        is CropAspectRatio.Fixed -> ratio.width.toFloat() / ratio.height
        CropAspectRatio.Original -> iw / ih
        CropAspectRatio.Freeform -> null
    }
    var zoom by remember(bitmap, frameAspect) { mutableFloatStateOf(1f) }
    var pan by remember(bitmap, frameAspect) { mutableStateOf(Offset.Zero) }
    var freeFrame by remember(bitmap, frameAspect, box) { mutableStateOf<Rect?>(null) }
    val outline = remember(shape) { shape.outline() }

    val center = Offset(box.width / 2f, box.height / 2f)
    val availW = (box.width - 2 * pad).coerceAtLeast(1f)
    val availH = (box.height - 2 * pad).coerceAtLeast(1f)

    // Fixed-aspect layout: frame centered in the box, image covering it.
    val fixedFrame: Rect = run {
        val a = frameAspect ?: 1f
        val (w, h) = if (availW / availH > a) (availH * a) to availH else availW to (availW / a)
        Rect(center.x - w / 2f, center.y - h / 2f, center.x + w / 2f, center.y + h / 2f)
    }
    val fit = min(availW / iw, availH / ih)
    val cover = max(fixedFrame.width / iw, fixedFrame.height / ih)

    fun clampPan(p: Offset, z: Float): Offset {
        val halfX = iw * cover * z / 2f - fixedFrame.width / 2f
        val halfY = ih * cover * z / 2f - fixedFrame.height / 2f
        return Offset(p.x.coerceIn(-halfX, halfX), p.y.coerceIn(-halfY, halfY))
    }

    val freeform = frameAspect == null
    val scale = if (freeform) fit else cover * zoom
    val imageCenter = if (freeform) center else center + clampPan(pan, zoom)
    val imageRect = Rect(
        imageCenter.x - iw * scale / 2f, imageCenter.y - ih * scale / 2f,
        imageCenter.x + iw * scale / 2f, imageCenter.y + ih * scale / 2f,
    )
    val frame: Rect = if (freeform) freeFrame ?: imageRect else fixedFrame

    SideEffect {
        if (imageRect.width > 0f && imageRect.height > 0f) {
            val l = ((frame.left - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
            val t = ((frame.top - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
            val r = ((frame.right - imageRect.left) / imageRect.width).coerceIn(l + 0.001f, 1f)
            val b = ((frame.bottom - imageRect.top) / imageRect.height).coerceIn(t + 0.001f, 1f)
            if (r > l && b > t) controller.viewRect = NormRect(l, t, r, b)
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(freeform, bitmap, box, frameAspect) {
                if (!freeform) {
                    detectTransformGestures { centroid, p, z, _ ->
                        val newZoom = (zoom * z).coerceIn(1f, 8f)
                        val applied = newZoom / zoom
                        val current = center + clampPan(pan, zoom)
                        val next = centroid + (current - centroid) * applied + p
                        zoom = newZoom
                        pan = clampPan(next - center, newZoom)
                    }
                } else {
                    var handle = NONE
                    detectDragGestures(
                        onDragStart = { o ->
                            val f = freeFrame ?: imageRect
                            handle = pickHandle(o, f, touchRadius)
                        },
                        onDragEnd = { handle = NONE },
                        onDragCancel = { handle = NONE },
                    ) { change, d ->
                        change.consume()
                        val f = freeFrame ?: imageRect
                        freeFrame = dragFrame(f, handle, d, imageRect, minFrame)
                    }
                }
            },
    ) {
        drawImage(
            bitmap,
            dstOffset = IntOffset(imageRect.left.roundToInt(), imageRect.top.roundToInt()),
            dstSize = IntSize(imageRect.width.roundToInt(), imageRect.height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
        val shapePath = Path().apply {
            if (outline == null) addRect(frame) else {
                outline.forEachIndexed { i, p ->
                    val x = frame.left + p.x * frame.width
                    val y = frame.top + p.y * frame.height
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
        val dim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, Size(size.width, size.height)))
            addPath(shapePath)
        }
        drawPath(dim, Color(0xB3000710))
        drawPath(shapePath, accent, style = Stroke(width = 2.dp.toPx()))
        if (outline == null) {
            val grid = Color.White.copy(alpha = 0.35f)
            for (i in 1..2) {
                val x = frame.left + frame.width * i / 3f
                val y = frame.top + frame.height * i / 3f
                drawLine(grid, Offset(x, frame.top), Offset(x, frame.bottom), 1.dp.toPx())
                drawLine(grid, Offset(frame.left, y), Offset(frame.right, y), 1.dp.toPx())
            }
            if (freeform) {
                for (corner in listOf(frame.topLeft, frame.topRight, frame.bottomLeft, frame.bottomRight)) {
                    drawCircle(accent, 7.dp.toPx(), corner)
                }
            }
        }
    }
}

private const val NONE = -1
private const val MOVE = 4

private fun pickHandle(point: Offset, frame: Rect, radius: Float): Int {
    val corners = listOf(frame.topLeft, frame.topRight, frame.bottomLeft, frame.bottomRight)
    val nearest = corners.indices.minBy { (corners[it] - point).getDistance() }
    return when {
        (corners[nearest] - point).getDistance() <= radius -> nearest
        frame.contains(point) -> MOVE
        else -> NONE
    }
}

private fun dragFrame(frame: Rect, handle: Int, delta: Offset, bounds: Rect, minSize: Float): Rect {
    var l = frame.left; var t = frame.top; var r = frame.right; var b = frame.bottom
    when (handle) {
        0 -> { l += delta.x; t += delta.y }
        1 -> { r += delta.x; t += delta.y }
        2 -> { l += delta.x; b += delta.y }
        3 -> { r += delta.x; b += delta.y }
        MOVE -> {
            val dx = delta.x.coerceIn(bounds.left - l, bounds.right - r)
            val dy = delta.y.coerceIn(bounds.top - t, bounds.bottom - b)
            return Rect(l + dx, t + dy, r + dx, b + dy)
        }
        else -> return frame
    }
    l = l.coerceIn(bounds.left, r - minSize)
    t = t.coerceIn(bounds.top, b - minSize)
    r = r.coerceIn(l + minSize, bounds.right)
    b = b.coerceIn(t + minSize, bounds.bottom)
    return Rect(l, t, r, b)
}
