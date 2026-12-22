package com.gitkmp.canvasimage.internal.engine

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.exifinterface.media.ExifInterface
import com.gitkmp.canvasimage.ExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.InputStream

@Composable
internal actual fun rememberImageCodec(): ImageCodec {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) { AndroidImageCodec(appContext) }
}

internal class AndroidImageCodec(context: Context) : ImageCodec {
    private val resolver: ContentResolver = context.contentResolver

    override suspend fun decode(uri: String, maxLongEdge: Int?): PixelImage = withContext(Dispatchers.IO) {
        try {
            decodeBlocking(uri, maxLongEdge)
        } catch (e: OutOfMemoryError) {
            throw InsufficientMemoryException(e)
        }
    }

    private fun decodeBlocking(uri: String, maxLongEdge: Int?): PixelImage {
        val parsed = Uri.parse(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(parsed).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("Not a decodable image: $uri")
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), maxLongEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = open(parsed).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("Decoder returned no bitmap for $uri")

        val orientation = open(parsed).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val oriented = decoded.applyOrientation(orientation)
        return try {
            oriented.toPixelImage(maxLongEdge)
        } finally {
            if (oriented !== decoded) decoded.recycle()
            oriented.recycle()
        }
    }

    override suspend fun encode(image: PixelImage, format: ExportFormat, quality: Int): ByteArray =
        withContext(Dispatchers.Default) {
            val bitmap = try {
                Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                throw InsufficientMemoryException(e)
            }
            try {
                val out = ByteArrayOutputStream()
                val compressFormat = when (format) {
                    ExportFormat.Jpeg -> Bitmap.CompressFormat.JPEG
                    ExportFormat.Png -> Bitmap.CompressFormat.PNG
                }
                check(bitmap.compress(compressFormat, quality, out)) { "Bitmap.compress failed" }
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }

    private fun open(uri: Uri): InputStream = when (uri.scheme) {
        null, "file" -> java.io.File(uri.path ?: uri.toString()).inputStream()
        else -> resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
    }

    private fun Bitmap.toPixelImage(maxLongEdge: Int?): PixelImage {
        // inSampleSize is a power of two so the result can still exceed the limit; trim it exactly.
        val scaled = if (maxLongEdge != null && maxOf(width, height) > maxLongEdge) {
            val scale = maxLongEdge.toFloat() / maxOf(width, height)
            Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
        } else {
            this
        }
        try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            return PixelImage(scaled.width, scaled.height, pixels)
        } finally {
            if (scaled !== this) scaled.recycle()
        }
    }

    private fun Bitmap.applyOrientation(orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return this
        }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    private fun sampleSize(longEdge: Int, maxLongEdge: Int?): Int {
        if (maxLongEdge == null) return 1
        var sample = 1
        while (longEdge / (sample * 2) >= maxLongEdge) sample *= 2
        return sample
    }
}
