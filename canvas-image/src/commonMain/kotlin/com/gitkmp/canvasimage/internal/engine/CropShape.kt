package com.gitkmp.canvasimage.internal.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Shape the final image is cut to. Pixels outside the shape become transparent, so exports that
 * use a shape must be encoded with an alpha-capable format (PNG).
 */
internal enum class CropShape(
    /** Width / height of the crop frame for this shape, or null if the frame can have any ratio. */
    val aspect: Float?,
) {
    Rectangle(null),
    Circle(1f),
    Rounded(null),
    Heart(1f),
    Star(1f),
    Hexagon(1f),
    Triangle(1f),
    Diamond(1f),
    ;

    /** Outline in 0..1 coordinates, or null for [Rectangle]. Shared by the pixel mask and the on-screen frame. */
    fun outline(): List<NormPoint>? = when (this) {
        Rectangle -> null
        Circle -> regular(96) { 0.5f + 0.5f * cos(it) to 0.5f + 0.5f * sin(it) }
        Rounded -> roundedRect()
        Heart -> fitted(120) { t ->
            val s = sin(t)
            (16f * s * s * s) to (-(13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t)))
        }
        Star -> fitted(10) { i ->
            val angle = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val r = if (i.toInt() % 2 == 0) 1f else 0.42f
            (r * cos(angle)) to (r * sin(angle))
        }
        Hexagon -> fitted(6) { i ->
            val angle = -PI.toFloat() / 2f + i * PI.toFloat() / 3f
            cos(angle) to sin(angle)
        }
        Triangle -> listOf(NormPoint(0.5f, 0f), NormPoint(1f, 1f), NormPoint(0f, 1f))
        Diamond -> listOf(NormPoint(0.5f, 0f), NormPoint(1f, 0.5f), NormPoint(0.5f, 1f), NormPoint(0f, 0.5f))
    }

    private inline fun regular(steps: Int, point: (Float) -> Pair<Float, Float>): List<NormPoint> =
        List(steps) { i -> point(2f * PI.toFloat() * i / steps).let { NormPoint(it.first, it.second) } }

    /** Samples [point] for parameters 0 until [steps] (t in radians for curves with many steps, index for polygons). */
    private inline fun fitted(steps: Int, point: (Float) -> Pair<Float, Float>): List<NormPoint> {
        val raw = List(steps) { i -> point(if (steps > 12) 2f * PI.toFloat() * i / steps else i.toFloat()) }
        val minX = raw.minOf { it.first }
        val maxX = raw.maxOf { it.first }
        val minY = raw.minOf { it.second }
        val maxY = raw.maxOf { it.second }
        return raw.map { NormPoint((it.first - minX) / (maxX - minX), (it.second - minY) / (maxY - minY)) }
    }

    private fun roundedRect(): List<NormPoint> {
        val r = 0.22f
        val corners = listOf(
            Triple(1f - r, r, -PI.toFloat() / 2f),
            Triple(1f - r, 1f - r, 0f),
            Triple(r, 1f - r, PI.toFloat() / 2f),
            Triple(r, r, PI.toFloat()),
        )
        return corners.flatMap { (cx, cy, start) ->
            List(9) { i ->
                val a = start + (PI.toFloat() / 2f) * i / 8f
                NormPoint(cx + r * cos(a), cy + r * sin(a))
            }
        }
    }
}

/** Cuts an image to a [CropShape] with anti-aliased edges. */
internal object ShapeMask {
    private const val SUB_SCANLINES = 4

    /** Applies [shape] in place to an image the caller owns. */
    fun applyInPlace(image: PixelImage, shape: CropShape) {
        val outline = shape.outline() ?: return
        val w = image.width
        val h = image.height
        val coverage = FloatArray(w)
        val crossings = ArrayList<Float>()
        for (y in 0 until h) {
            coverage.fill(0f)
            for (s in 0 until SUB_SCANLINES) {
                val ny = (y + (s + 0.5f) / SUB_SCANLINES) / h
                crossings.clear()
                for (i in outline.indices) {
                    val a = outline[i]
                    val b = outline[(i + 1) % outline.size]
                    if ((a.y <= ny && b.y > ny) || (b.y <= ny && a.y > ny)) {
                        crossings += (a.x + (ny - a.y) / (b.y - a.y) * (b.x - a.x)) * w
                    }
                }
                crossings.sort()
                var k = 0
                while (k + 1 < crossings.size) {
                    addSpan(coverage, crossings[k], crossings[k + 1], w)
                    k += 2
                }
            }
            val row = y * w
            for (x in 0 until w) {
                val c = (coverage[x] / SUB_SCANLINES).coerceIn(0f, 1f)
                val p = image.pixels[row + x]
                image.pixels[row + x] = if (c >= 0.999f) p else (((p.alpha * c + 0.5f).toInt().coerceIn(0, 255)) shl 24) or (p and 0xFFFFFF)
            }
        }
    }

    private fun addSpan(coverage: FloatArray, from: Float, to: Float, width: Int) {
        val a = from.coerceIn(0f, width.toFloat())
        val b = to.coerceIn(0f, width.toFloat())
        if (b <= a) return
        val first = floor(a).toInt().coerceAtMost(width - 1)
        val last = floor(b).toInt().coerceAtMost(width - 1)
        if (first == last) {
            coverage[first] += b - a
            return
        }
        coverage[first] += (first + 1) - a
        for (x in first + 1 until last) coverage[x] += 1f
        coverage[last] += b - last
    }
}
