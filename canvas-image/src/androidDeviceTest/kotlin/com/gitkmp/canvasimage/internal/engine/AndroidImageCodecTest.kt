package com.gitkmp.canvasimage.internal.engine

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gitkmp.canvasimage.ExportFormat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidImageCodecTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val codec = AndroidImageCodec(context)
    private val files = mutableListOf<File>()

    @After
    fun cleanUp() = files.forEach { it.delete() }

    private fun writeJpeg(width: Int, height: Int, orientation: Int? = null): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Left half red, right half blue so orientation mistakes are detectable.
        for (x in 0 until width) for (y in 0 until height) bitmap.setPixel(x, y, if (x < width / 2) Color.RED else Color.BLUE)
        val file = File.createTempFile("codec", ".jpg", context.cacheDir).also { files += it }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        if (orientation != null) {
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
        }
        return file
    }

    @Test
    fun decodesFileUriAtFullSize() = runBlocking {
        val image = codec.decode(writeJpeg(64, 32).toURI().toString(), maxLongEdge = null)
        assertEquals(64 to 32, image.width to image.height)
        assertTrue(Color.red(image.pixels[0]) > 200)
    }

    @Test
    fun decodesPlainPaths() = runBlocking {
        val image = codec.decode(writeJpeg(16, 16).absolutePath, maxLongEdge = null)
        assertEquals(16, image.width)
    }

    @Test
    fun downsamplesToTheRequestedLongEdge() = runBlocking {
        val image = codec.decode(writeJpeg(1000, 500).absolutePath, maxLongEdge = 300)
        assertEquals(300, image.longEdge)
        assertEquals(150, image.height)
    }

    @Test
    fun appliesExifRotation() = runBlocking {
        val image = codec.decode(writeJpeg(60, 20, ExifInterface.ORIENTATION_ROTATE_90).absolutePath, null)
        assertEquals(20 to 60, image.width to image.height)
        // Rotating 90° clockwise moves the red left half to the top.
        assertTrue(Color.red(image.pixels[5 * image.width + 10]) > 200)
        assertTrue(Color.blue(image.pixels[55 * image.width + 10]) > 200)
    }

    @Test
    fun pngRoundTripIsLossless() = runBlocking {
        val original = PixelImage(2, 2, intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt()))
        val bytes = codec.encode(original, ExportFormat.Png, 100)
        val file = File.createTempFile("png", ".png", context.cacheDir).also { files += it; it.writeBytes(bytes) }
        val decoded = codec.decode(file.absolutePath, null)
        assertTrue(original.pixels.contentEquals(decoded.pixels))
    }

    @Test
    fun jpegEncodingHonoursQuality() = runBlocking {
        val noisy = PixelImage(128, 128, IntArray(128 * 128) { (it * 2654435761L).toInt() or (0xFF shl 24) })
        val low = codec.encode(noisy, ExportFormat.Jpeg, 10)
        val high = codec.encode(noisy, ExportFormat.Jpeg, 95)
        assertTrue(low.size < high.size)
        assertEquals(0xFF.toByte(), low[0]) // JPEG SOI marker
        assertEquals(0xD8.toByte(), low[1])
    }

    @Test
    fun undecodableFilesFailInsteadOfReturningGarbage() {
        val file = File.createTempFile("bad", ".jpg", context.cacheDir).also { files += it; it.writeText("not an image") }
        val failure = runCatching { runBlocking { codec.decode(file.absolutePath, null) } }
        assertTrue(failure.isFailure)
    }

    @Test
    fun missingFilesFail() {
        assertTrue(runCatching { runBlocking { codec.decode("/no/such/file.jpg", null) } }.isFailure)
    }

    @Test
    fun fullPipelineExportDecodesAndReencodes() = runBlocking {
        val source = codec.decode(writeJpeg(800, 600).absolutePath, null)
        val recipe = EditRecipe(
            geometry = Geometry(quarterTurns = 1),
            adjustments = Adjustments(brightness = 0.1f),
            filters = listOf(FilterSpec(FilterType.Vignette, 0.5f)),
        )
        val out = RenderPipeline.render(source, recipe, RenderOptions(maxLongEdge = 400))
        val bytes = codec.encode(out, ExportFormat.Jpeg, 90)
        assertEquals(300 to 400, out.width to out.height)
        assertTrue(bytes.size > 100)
    }
}
