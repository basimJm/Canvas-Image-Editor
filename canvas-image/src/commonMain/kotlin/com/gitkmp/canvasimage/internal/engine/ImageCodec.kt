package com.gitkmp.canvasimage.internal.engine

import androidx.compose.runtime.Composable
import com.gitkmp.canvasimage.ExportFormat

/**
 * Platform boundary of the engine: turning encoded files into [PixelImage]s and back.
 * Everything else in the pipeline is shared Kotlin.
 *
 * Implementations must be safe to call from any dispatcher and must not touch the UI thread.
 */
internal interface ImageCodec {
    /**
     * Decodes the image at [uri] (a content URI on Android, a file path or `file://` URL on iOS),
     * applying EXIF orientation. If the longest edge exceeds [maxLongEdge] it is downsampled
     * during decoding so the full-size bitmap is never held in memory.
     */
    suspend fun decode(uri: String, maxLongEdge: Int?): PixelImage

    /** Encodes [image]; [quality] (1..100) is ignored for PNG. */
    suspend fun encode(image: PixelImage, format: ExportFormat, quality: Int): ByteArray
}

@Composable
internal expect fun rememberImageCodec(): ImageCodec

/** Thrown by codecs when the image cannot be processed at the requested size without exhausting memory. */
internal class InsufficientMemoryException(cause: Throwable? = null) : Exception("Insufficient memory", cause)
