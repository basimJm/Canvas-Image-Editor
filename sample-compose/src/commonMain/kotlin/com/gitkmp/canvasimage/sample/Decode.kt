package com.gitkmp.canvasimage.sample

import androidx.compose.ui.graphics.ImageBitmap

/** Decodes encoded image bytes (JPEG/PNG) for display. Returns null if undecodable. */
expect fun decodeToImageBitmap(bytes: ByteArray): ImageBitmap?
