package com.gitkmp.canvasimage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.gitkmp.canvasimage.internal.acquisition.AcquisitionOutcome
import com.gitkmp.canvasimage.internal.acquisition.ImageAcquisitionScreen
import com.gitkmp.canvasimage.internal.editor.EditorScreen
import com.gitkmp.canvasimage.internal.ui.CanvasImageThemeHost

/**
 * Complete image flow: pick or capture image(s) → edit → export.
 *
 * When several images are selected they are edited one after another and delivered together.
 * The editor is styled by [CanvasImageConfig.theme] and does not depend on the host's `MaterialTheme`.
 *
 * @param config Feature, crop, export and source configuration.
 * @param onResult Called once with [CanvasImageResult.Success] or [CanvasImageResult.Failure].
 * @param onDismiss Called when the user cancels at any step.
 */
@Composable
public fun CanvasImageEditor(
    onResult: (CanvasImageResult) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    config: CanvasImageConfig = CanvasImageConfig.Default,
) {
    // Unique per launch so ViewModels from a previous (dismissed) launch are never reused.
    val session = rememberSaveable { kotlin.random.Random.nextLong().toString() }
    var uris by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var index by rememberSaveable { mutableStateOf(0) }
    // Exported images are not saveable; they are only held for the duration of the flow.
    val exported = androidx.compose.runtime.remember { mutableListOf<EditedImage>() }
    val currentResult by rememberUpdatedState(onResult)
    val currentDismiss by rememberUpdatedState(onDismiss)

    CanvasImageThemeHost(config.theme) {
        val picked = uris
        if (picked == null) {
            ImageAcquisitionScreen(
                config = config.sources,
                sessionKey = session,
                onOutcome = { outcome ->
                    when (outcome) {
                        is AcquisitionOutcome.Picked -> uris = outcome.images.map { it.uri }
                        AcquisitionOutcome.Cancelled -> currentDismiss()
                    }
                },
                modifier = modifier,
            )
        } else if (index < picked.size) {
            EditorScreen(
                uri = picked[index],
                sessionKey = session,
                config = config,
                onExported = { image ->
                    exported += image
                    if (index + 1 >= picked.size) currentResult(CanvasImageResult.Success(exported.toList()))
                    else index += 1
                },
                onFailed = { currentResult(CanvasImageResult.Failure(it)) },
                onClose = { currentDismiss() },
                modifier = modifier,
            )
        }
    }
}
