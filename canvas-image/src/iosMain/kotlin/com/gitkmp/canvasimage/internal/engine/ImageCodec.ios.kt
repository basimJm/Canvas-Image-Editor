@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.gitkmp.canvasimage.internal.engine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.gitkmp.canvasimage.ExportFormat
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.IntVar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFNumberGetValue
import platform.CoreFoundation.CFNumberRef
import platform.CoreFoundation.CFURLRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberDoubleType
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSURL
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithURL
import platform.ImageIO.kCGImageDestinationLossyCompressionQuality
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef

@Composable
internal actual fun rememberImageCodec(): ImageCodec = remember { IosImageCodec() }

private val BITMAP_INFO_PREMULTIPLIED_BGRA: UInt = 2u or 0x2000u // AlphaPremultipliedFirst | ByteOrder32Little

internal class IosImageCodec : ImageCodec {

    override suspend fun decode(uri: String, maxLongEdge: Int?): PixelImage = withContext(Dispatchers.Default) {
        val path = uri.removePrefix("file://")
        val url: CFURLRef = requireNotNull(CFBridgingRetain(NSURL.fileURLWithPath(path))).reinterpret()
        val source = CGImageSourceCreateWithURL(url, null)
        CFRelease(url)
        requireNotNull(source) { "Not a decodable image: $uri" }
        try {
            val props = CGImageSourceCopyPropertiesAtIndex(source, 0u, null)
            val nativeLongEdge = props?.let { readLongEdge(it) }
            props?.let { CFRelease(it) }
            val target = listOfNotNull(maxLongEdge, nativeLongEdge).minOrNull() ?: DEFAULT_THUMBNAIL_EDGE

            val options = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
            // Applies EXIF orientation so callers always get upright pixels.
            CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
            val size = memScoped {
                val v = alloc<IntVar>().also { it.value = target }
                CFNumberCreate(kCFAllocatorDefault, kCFNumberIntType, v.ptr)
            }
            CFDictionaryAddValue(options, kCGImageSourceThumbnailMaxPixelSize, size)
            val cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0u, options)
            CFRelease(size)
            CFRelease(options)
            requireNotNull(cgImage) { "ImageIO could not decode $uri" }
            try {
                drawToPixels(cgImage)
            } finally {
                CGImageRelease(cgImage)
            }
        } finally {
            CFRelease(source)
        }
    }

    override suspend fun encode(image: PixelImage, format: ExportFormat, quality: Int): ByteArray =
        withContext(Dispatchers.Default) {
            // CoreGraphics expects premultiplied alpha; JPEG ignores alpha so it is flattened as opaque.
            val premultiplied = IntArray(image.pixels.size) { i ->
                val p = image.pixels[i]
                val a = if (format == ExportFormat.Jpeg) 255 else p.alpha
                if (a == 255) p or (0xFF shl 24) else argb(a, p.red * a / 255, p.green * a / 255, p.blue * a / 255)
            }
            val cgImage = premultiplied.usePinned { pinned ->
                val space = CGColorSpaceCreateDeviceRGB()
                val ctx = CGBitmapContextCreate(
                    pinned.addressOf(0), image.width.convert(), image.height.convert(), 8u, (image.width * 4).convert(),
                    space, BITMAP_INFO_PREMULTIPLIED_BGRA,
                )
                CGColorSpaceRelease(space)
                requireNotNull(ctx) { "Could not create bitmap context" }
                val img = CGBitmapContextCreateImage(ctx)
                CGContextRelease(ctx)
                img
            }
            requireNotNull(cgImage) { "Could not create CGImage" }

            val data = CFDataCreateMutable(kCFAllocatorDefault, 0)
            val uti = CFStringCreateWithCString(
                kCFAllocatorDefault,
                if (format == ExportFormat.Jpeg) "public.jpeg" else "public.png",
                kCFStringEncodingUTF8,
            )
            try {
                val destination = CGImageDestinationCreateWithData(data, uti, 1u, null)
                requireNotNull(destination) { "Could not create image destination" }
                try {
                    val options = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
                    val q = memScoped {
                        val v = alloc<DoubleVar>().also { it.value = quality / 100.0 }
                        CFNumberCreate(kCFAllocatorDefault, kCFNumberDoubleType, v.ptr)
                    }
                    CFDictionaryAddValue(options, kCGImageDestinationLossyCompressionQuality, q)
                    CGImageDestinationAddImage(destination, cgImage, options)
                    CFRelease(q)
                    CFRelease(options)
                    check(CGImageDestinationFinalize(destination)) { "Image encoding failed" }
                } finally {
                    CFRelease(destination)
                }
                CFDataGetBytePtr(data)!!.readBytes(CFDataGetLength(data).toInt())
            } finally {
                CFRelease(uti)
                CFRelease(data)
                CGImageRelease(cgImage)
            }
        }

    private fun readLongEdge(props: CFDictionaryRef): Int? {
        fun read(key: CPointer<*>?): Int? {
            val raw = CFDictionaryGetValue(props, key) ?: return null
            val number: CFNumberRef = raw.reinterpret()
            return memScoped {
                val v = alloc<IntVar>()
                if (CFNumberGetValue(number, kCFNumberIntType, v.ptr)) v.value else null
            }
        }
        val w = read(kCGImagePropertyPixelWidth) ?: return null
        val h = read(kCGImagePropertyPixelHeight) ?: return null
        return maxOf(w, h)
    }

    private fun drawToPixels(cgImage: platform.CoreGraphics.CGImageRef): PixelImage {
        val width = CGImageGetWidth(cgImage).toInt()
        val height = CGImageGetHeight(cgImage).toInt()
        val pixels = IntArray(width * height)
        pixels.usePinned { pinned ->
            val space = CGColorSpaceCreateDeviceRGB()
            val ctx = CGBitmapContextCreate(
                pinned.addressOf(0), width.convert(), height.convert(), 8u, (width * 4).convert(),
                space, BITMAP_INFO_PREMULTIPLIED_BGRA,
            )
            CGColorSpaceRelease(space)
            requireNotNull(ctx) { "Could not create bitmap context" }
            CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cgImage)
            CGContextRelease(ctx)
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p.alpha
            if (a in 1..254) pixels[i] = argb(a, p.red * 255 / a, p.green * 255 / a, p.blue * 255 / a)
        }
        return PixelImage(width, height, pixels)
    }

    private companion object {
        const val DEFAULT_THUMBNAIL_EDGE = 16384
    }
}
