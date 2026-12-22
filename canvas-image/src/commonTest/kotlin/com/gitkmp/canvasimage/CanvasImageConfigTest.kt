package com.gitkmp.canvasimage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasImageConfigTest {
    @Test
    fun defaultsEnableEverything() {
        val config = CanvasImageConfig.Default
        assertEquals(EditorFeature.entries.toSet(), config.features)
        assertEquals(ExportFormat.Jpeg, config.export.format)
        assertEquals(90, config.export.quality)
        assertTrue(config.sources.galleryEnabled && config.sources.cameraEnabled)
        assertFalse(config.sources.allowMultiple)
    }

    @Test
    fun dslOverridesAreApplied() {
        val config = CanvasImageConfig {
            features = setOf(EditorFeature.Crop)
            sources = ImageSourceConfig(cameraEnabled = false, maxSelection = 5)
        }
        assertTrue(config.isEnabled(EditorFeature.Crop))
        assertFalse(config.isEnabled(EditorFeature.Text))
        assertTrue(config.sources.allowMultiple)
    }

    @Test
    fun emptyFeatureSetIsRejected() {
        assertFailsWith<IllegalArgumentException> { CanvasImageConfig { features = emptySet() } }
    }

    @Test
    fun invalidExportQualityIsRejected() {
        assertFailsWith<IllegalArgumentException> { ExportConfig(quality = 0) }
        assertFailsWith<IllegalArgumentException> { ExportConfig(quality = 101) }
    }

    @Test
    fun sourcesRequireAtLeastOneEnabled() {
        assertFailsWith<IllegalArgumentException> { ImageSourceConfig(galleryEnabled = false, cameraEnabled = false) }
        assertFailsWith<IllegalArgumentException> { ImageSourceConfig(maxSelection = 0) }
    }

    @Test
    fun sizeLimitsMustBePositive() {
        assertFailsWith<IllegalArgumentException> { ImageSizeLimits(maxInputLongEdge = 0) }
        assertFailsWith<IllegalArgumentException> { ImageSizeLimits(maxOutputLongEdge = -1) }
    }

    @Test
    fun cropDefaultMustBeAvailable() {
        assertFailsWith<IllegalArgumentException> {
            CropConfig(defaultRatio = CropAspectRatio.Square, availableRatios = listOf(CropAspectRatio.Freeform))
        }
        assertFailsWith<IllegalArgumentException> { CropAspectRatio.Fixed(0, 3) }
        assertEquals(CropAspectRatio.Fixed(16, 9), CropAspectRatio.Ratio16x9)
    }
}
