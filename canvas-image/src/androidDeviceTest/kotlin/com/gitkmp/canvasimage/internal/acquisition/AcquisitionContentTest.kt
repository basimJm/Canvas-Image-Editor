package com.gitkmp.canvasimage.internal.acquisition

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource
import com.gitkmp.canvasimage.ImageSourceConfig
import com.gitkmp.canvasimage.internal.acquisition.AcquisitionState.Phase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertIs

@RunWith(AndroidJUnit4::class)
class AcquisitionContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<AcquisitionIntent>()

    private fun show(
        phase: Phase = Phase.Idle,
        config: ImageSourceConfig = ImageSourceConfig(),
        cameraAvailable: Boolean = true,
    ) {
        compose.setContent {
            AcquisitionContent(
                state = AcquisitionState(phase),
                config = config,
                cameraAvailable = cameraAvailable,
                onIntent = { intents += it },
            )
        }
    }

    @Test
    fun galleryAndCameraButtonsDispatchSourceSelection() {
        show()
        compose.onNodeWithTag(AcquisitionTags.Gallery).performClick()
        compose.onNodeWithTag(AcquisitionTags.Camera).performClick()

        assertEquals(
            listOf(ImageSource.Gallery, ImageSource.Camera),
            intents.map { assertIs<AcquisitionIntent.SourceSelected>(it).source },
        )
    }

    @Test
    fun cameraButtonHiddenWhenDisabledByConfigOrUnavailable() {
        show(config = ImageSourceConfig(cameraEnabled = false))
        compose.onNodeWithTag(AcquisitionTags.Camera).assertDoesNotExist()
        compose.onNodeWithTag(AcquisitionTags.Gallery).assertIsDisplayed()
    }

    @Test
    fun cameraButtonHiddenWithoutCameraHardware() {
        show(cameraAvailable = false)
        compose.onNodeWithTag(AcquisitionTags.Camera).assertDoesNotExist()
    }

    @Test
    fun busyStateDisablesSourceButtons() {
        show(phase = Phase.Launching(ImageSource.Gallery))
        compose.onNodeWithTag(AcquisitionTags.Gallery).assertIsNotEnabled()
    }

    @Test
    fun permanentlyDeniedShowsMessageAndOpensSettings() {
        show(phase = Phase.PermissionBlocked(PermissionState.PermanentlyDenied))
        compose.onNodeWithTag(AcquisitionTags.Message).assertIsDisplayed()
        compose.onNodeWithTag(AcquisitionTags.OpenSettings).performClick()
        assertIs<AcquisitionIntent.OpenSettingsClicked>(intents.single())
    }

    @Test
    fun requestableDenialHasNoSettingsShortcut() {
        show(phase = Phase.PermissionBlocked(PermissionState.Requestable))
        compose.onNodeWithTag(AcquisitionTags.Message).assertIsDisplayed()
        compose.onNodeWithTag(AcquisitionTags.OpenSettings).assertDoesNotExist()
    }

    @Test
    fun errorIsShownAndCancelRequestsClose() {
        show(phase = Phase.Failed(CanvasImageError.SourceUnavailable(ImageSource.Camera)))
        compose.onNodeWithTag(AcquisitionTags.Message).assertIsDisplayed()
        compose.onNodeWithTag(AcquisitionTags.Close).performClick()
        assertIs<AcquisitionIntent.CloseRequested>(intents.single())
    }
}
