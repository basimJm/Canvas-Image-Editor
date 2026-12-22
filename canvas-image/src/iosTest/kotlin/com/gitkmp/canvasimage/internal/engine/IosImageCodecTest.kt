@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.gitkmp.canvasimage.internal.engine

import com.gitkmp.canvasimage.ExportFormat
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IosImageCodecTest {
    private val codec = IosImageCodec()
    private val written = mutableListOf<String>()

    @AfterTest
    fun cleanUp() = written.forEach { NSFileManager.defaultManager.removeItemAtPath(it, null) }

    private fun write(bytes: ByteArray, extension: String): String {
        val path = NSTemporaryDirectory() + NSUUID().UUIDString + "." + extension
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.convert()) }
        check(data.writeToFile(path, true)) { "could not write $path" }
        written += path
        return path
    }

    private fun halves(w: Int, h: Int) = PixelImage(w, h, IntArray(w * h) { if (it % w < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() })

    @Test
    fun pngRoundTripIsLossless() = runTest {
        val original = PixelImage(2, 2, intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt()))
        val path = write(codec.encode(original, ExportFormat.Png, 100), "png")
        val decoded = codec.decode(path, null)
        assertEquals(2 to 2, decoded.width to decoded.height)
        assertContentEquals(original.pixels, decoded.pixels)
    }

    @Test
    fun jpegRoundTripKeepsSizeAndColors() = runTest {
        val path = write(codec.encode(halves(64, 32), ExportFormat.Jpeg, 95), "jpg")
        val decoded = codec.decode("file://$path", null)
        assertEquals(64 to 32, decoded.width to decoded.height)
        assertTrue(decoded.pixels[5].red > 200 && decoded.pixels[60].blue > 200)
    }

    @Test
    fun decodeDownsamplesToLongEdge() = runTest {
        val path = write(codec.encode(halves(1000, 500), ExportFormat.Png, 100), "png")
        val decoded = codec.decode(path, 300)
        assertEquals(300, decoded.longEdge)
        assertEquals(150, decoded.height)
    }

    @Test
    fun jpegQualityAffectsSizeAndHeaderIsValid() = runTest {
        val noisy = PixelImage(128, 128, IntArray(128 * 128) { (it * 2654435761L).toInt() or (0xFF shl 24) })
        val low = codec.encode(noisy, ExportFormat.Jpeg, 10)
        val high = codec.encode(noisy, ExportFormat.Jpeg, 95)
        assertTrue(low.size < high.size)
        assertEquals(0xFF.toByte(), low[0])
        assertEquals(0xD8.toByte(), low[1])
    }

    @Test
    fun translucentPngKeepsAlpha() = runTest {
        val original = PixelImage(2, 1, intArrayOf(0x80FF0000.toInt(), 0x00000000))
        val decoded = codec.decode(write(codec.encode(original, ExportFormat.Png, 100), "png"), null)
        assertTrue(decoded.pixels[0].alpha in 126..130)
        assertTrue(decoded.pixels[0].red >= 250)
        assertEquals(0, decoded.pixels[1].alpha)
    }

    @Test
    fun invalidAndMissingFilesFail() = runTest {
        val bad = write("not an image".encodeToByteArray(), "jpg")
        assertFailsWith<IllegalArgumentException> { codec.decode(bad, null) }
        assertFailsWith<IllegalArgumentException> { codec.decode("/no/such/file.jpg", null) }
    }
}
