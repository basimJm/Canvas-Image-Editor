package com.gitkmp.canvasimage.internal.engine

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

internal actual fun PixelImage.toImageBitmap(): ImageBitmap {
    // ARGB ints laid out little-endian are BGRA bytes.
    val bytes = ByteArray(pixels.size * 4)
    var o = 0
    for (p in pixels) {
        bytes[o++] = p.blue.toByte()
        bytes[o++] = p.green.toByte()
        bytes[o++] = p.red.toByte()
        bytes[o++] = p.alpha.toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
    return Image.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}
