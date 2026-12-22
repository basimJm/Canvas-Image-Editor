package com.gitkmp.canvasimage.internal.engine

import androidx.compose.ui.graphics.ImageBitmap

/** Converts engine pixels to a Compose bitmap for display. Allocates; call off the hot path (once per rendered frame). */
internal expect fun PixelImage.toImageBitmap(): ImageBitmap
