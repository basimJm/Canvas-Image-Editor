package com.gitkmp.canvasimage.internal.acquisition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.gitkmp.canvasimage.internal.ui.Glyph
import com.gitkmp.canvasimage.internal.ui.GlyphIcon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.initializer
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource
import com.gitkmp.canvasimage.ImageSourceConfig
import com.gitkmp.canvasimage.internal.acquisition.AcquisitionState.Phase

internal object AcquisitionTags {
    const val Gallery = "canvasimage.acquisition.gallery"
    const val Camera = "canvasimage.acquisition.camera"
    const val Close = "canvasimage.acquisition.close"
    const val Message = "canvasimage.acquisition.message"
    const val OpenSettings = "canvasimage.acquisition.openSettings"
}

/**
 * Source selection step: wires the MVI [AcquisitionViewModel] to the platform gateway.
 * UI is deliberately minimal here; the final editor styling and localisation arrive in the UI phase.
 */
@Composable
internal fun ImageAcquisitionScreen(
    config: ImageSourceConfig,
    sessionKey: String,
    onOutcome: (AcquisitionOutcome) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel<AcquisitionViewModel>(
        key = "acquisition:$sessionKey",
        factory = viewModelFactory { initializer { AcquisitionViewModel(config) } },
    )
    val state by viewModel.state.collectAsState()
    val gateway = rememberImageSourceGateway(config.maxSelection) {
        viewModel.dispatch(AcquisitionIntent.FromPlatform(it))
    }
    val currentGateway by rememberUpdatedState(gateway)
    val currentOnOutcome by rememberUpdatedState(onOutcome)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                AcquisitionEffect.CheckCameraPermission -> currentGateway.checkCameraPermission()
                AcquisitionEffect.RequestCameraPermission -> currentGateway.requestCameraPermission()
                is AcquisitionEffect.LaunchGallery -> currentGateway.launchGallery()
                AcquisitionEffect.LaunchCamera -> currentGateway.launchCamera()
                AcquisitionEffect.OpenAppSettings -> currentGateway.openAppSettings()
                is AcquisitionEffect.Deliver -> currentOnOutcome(effect.outcome)
            }
        }
    }

    AcquisitionContent(
        state = state,
        config = config,
        cameraAvailable = remember(gateway) { gateway.isCameraAvailable },
        onIntent = viewModel::dispatch,
        modifier = modifier,
    )
}

@Composable
internal fun AcquisitionContent(
    state: AcquisitionState,
    config: ImageSourceConfig,
    cameraAvailable: Boolean,
    onIntent: (AcquisitionIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            AcquisitionStrings.Title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            AcquisitionStrings.Subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))

        if (state.isBusy) {
            CircularProgressIndicator(
                modifier = Modifier.semantics { contentDescription = AcquisitionStrings.Loading },
            )
        }

        if (config.galleryEnabled) {
            SourceCard(
                glyph = Glyph.Gallery,
                title = AcquisitionStrings.Gallery,
                subtitle = AcquisitionStrings.GalleryHint,
                enabled = !state.isBusy,
                onClick = { onIntent(AcquisitionIntent.SourceSelected(ImageSource.Gallery)) },
                modifier = Modifier.testTag(AcquisitionTags.Gallery),
            )
        }
        if (config.cameraEnabled && cameraAvailable) {
            SourceCard(
                glyph = Glyph.Camera,
                title = AcquisitionStrings.Camera,
                subtitle = AcquisitionStrings.CameraHint,
                enabled = !state.isBusy,
                onClick = { onIntent(AcquisitionIntent.SourceSelected(ImageSource.Camera)) },
                modifier = Modifier.testTag(AcquisitionTags.Camera),
            )
        }

        when (val phase = state.phase) {
            is Phase.PermissionBlocked -> MessageBlock(
                text = AcquisitionStrings.permissionMessage(phase.permission),
                actions = {
                    if (phase.permission == PermissionState.PermanentlyDenied) {
                        TextButton(
                            onClick = { onIntent(AcquisitionIntent.OpenSettingsClicked) },
                            modifier = Modifier.testTag(AcquisitionTags.OpenSettings),
                        ) { Text(AcquisitionStrings.OpenSettings) }
                    }
                    TextButton(onClick = { onIntent(AcquisitionIntent.MessageDismissed) }) {
                        Text(AcquisitionStrings.Dismiss)
                    }
                },
            )
            is Phase.Failed -> MessageBlock(
                text = AcquisitionStrings.errorMessage(phase.error),
                actions = {
                    TextButton(onClick = { onIntent(AcquisitionIntent.MessageDismissed) }) {
                        Text(AcquisitionStrings.Dismiss)
                    }
                },
            )
            else -> Unit
        }

        TextButton(
            onClick = { onIntent(AcquisitionIntent.CloseRequested) },
            modifier = Modifier.testTag(AcquisitionTags.Close),
        ) { Text(AcquisitionStrings.Cancel, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    }
}

@Composable
private fun SourceCard(
    glyph: Glyph,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .widthIn(max = 480.dp)
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surface)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, scheme.onPrimary, size = 26.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MessageBlock(text: String, actions: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(AcquisitionTags.Message),
        )
        Row { actions() }
    }
}

/** Default English strings; replaced by configurable/localised resources in the UI phase. */
internal object AcquisitionStrings {
    const val Title = "Add a photo"
    const val Subtitle = "Pick an image to start editing"
    const val GalleryHint = "Pick from your photo library"
    const val CameraHint = "Capture a new picture"
    const val Gallery = "Choose from gallery"
    const val Camera = "Take a photo"
    const val Cancel = "Cancel"
    const val Dismiss = "OK"
    const val OpenSettings = "Open Settings"
    const val Loading = "Loading"

    fun permissionMessage(state: PermissionState): String = when (state) {
        PermissionState.Restricted -> "Camera access is restricted on this device."
        PermissionState.PermanentlyDenied -> "Camera access is turned off. Enable it in Settings to take photos."
        else -> "Camera permission is needed to take photos."
    }

    fun errorMessage(error: CanvasImageError): String = when (error) {
        is CanvasImageError.SourceUnavailable -> "This option is not available on your device."
        is CanvasImageError.PermissionDenied -> "Permission denied."
        is CanvasImageError.DecodeFailed -> "That image couldn't be opened."
        is CanvasImageError.OutOfMemory -> "The image is too large to open."
        is CanvasImageError.ExportFailed,
        is CanvasImageError.Unknown -> "Something went wrong. Please try again."
    }
}
