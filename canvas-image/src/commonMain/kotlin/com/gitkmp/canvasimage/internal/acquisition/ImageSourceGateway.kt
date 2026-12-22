package com.gitkmp.canvasimage.internal.acquisition

import androidx.compose.runtime.Composable

/**
 * Creates the platform [ImageSourceGateway]. All results are reported through [onEvent] on the main thread.
 * [maxSelection] is the maximum number of gallery images (the camera always yields one).
 * This is the only platform-specific entry point of the acquisition feature.
 */
@Composable
internal expect fun rememberImageSourceGateway(maxSelection: Int, onEvent: (GatewayEvent) -> Unit): ImageSourceGateway
