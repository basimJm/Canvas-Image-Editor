package com.gitkmp.canvasimage.sample

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.gitkmp.canvasimage.CanvasImageShapes
import com.gitkmp.canvasimage.CanvasImageTheme
import com.gitkmp.canvasimage.CanvasImageTypography
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gitkmp.canvasimage.CanvasImageConfig
import com.gitkmp.canvasimage.CanvasImageEditor
import com.gitkmp.canvasimage.CanvasImageResult
import com.gitkmp.canvasimage.EditedImage
import com.gitkmp.canvasimage.EditorFeature
import com.gitkmp.canvasimage.ExportConfig
import com.gitkmp.canvasimage.ExportFormat
import com.gitkmp.canvasimage.ImageSourceConfig

@Composable
fun App() {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) { SampleScreen() }
    }
}

@Composable
private fun SampleScreen() {
    // Saveable so the flow survives process death while the camera app is in the foreground.
    var editing by rememberSaveable { mutableStateOf(false) }
    var enabled by rememberSaveable(stateSaver = FeatureSetSaver) { mutableStateOf(EditorFeature.entries.toSet()) }
    var png by rememberSaveable { mutableStateOf(false) }
    var multiple by rememberSaveable { mutableStateOf(false) }
    var light by rememberSaveable { mutableStateOf(false) }
    var accentIndex by rememberSaveable { mutableStateOf(0) }
    var radius by rememberSaveable { mutableStateOf(14f) }
    var fontScale by rememberSaveable { mutableStateOf(1f) }
    var outcome by remember { mutableStateOf<String?>(null) }
    var images by remember { mutableStateOf<List<EditedImage>>(emptyList()) }

    if (editing) {
        // Built per launch so toggles take effect; consumers would typically keep one config.
        val config = remember {
            CanvasImageConfig {
                features = enabled
                theme = buildTheme(light, Accents[accentIndex], radius, fontScale)
                export = ExportConfig(if (png) ExportFormat.Png else ExportFormat.Jpeg, quality = 90)
                sources = ImageSourceConfig(maxSelection = if (multiple) 5 else 1)
            }
        }
        CanvasImageEditor(
            config = config,
            onResult = { result ->
                editing = false
                when (result) {
                    is CanvasImageResult.Success -> {
                        images = result.images
                        outcome = "Saved ${result.images.size} image(s)"
                    }
                    is CanvasImageResult.Failure -> outcome = "Error: ${result.error.message}"
                    CanvasImageResult.Cancelled -> outcome = "Cancelled"
                }
            },
            onDismiss = {
                editing = false
                outcome = "Cancelled"
            },
        )
        return
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("CanvasImage sample", style = MaterialTheme.typography.headlineSmall)
        Button(onClick = { outcome = null; editing = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Open editor")
        }
        outcome?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        images.forEach { image ->
            val bitmap = remember(image) { decodeToImageBitmap(image.bytes) }
            Text("${image.format} · ${image.width}×${image.height} · ${image.bytes.size / 1024} KB")
            if (bitmap != null) Image(bitmap, "Edited image", Modifier.fillMaxWidth().heightIn(max = 360.dp))
        }

        Text("Configuration", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        SwitchRow("Export as PNG (else JPEG)", png) { png = it }
        SwitchRow("Select multiple (up to 5)", multiple) { multiple = it }
        Text("Theme", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        SwitchRow("Light theme", light) { light = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Accents.forEachIndexed { i, c ->
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(c)
                        .border(if (i == accentIndex) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { accentIndex = i },
                )
            }
        }
        Text("Corner radius: ${radius.toInt()} dp")
        Slider(radius, { radius = it }, valueRange = 0f..28f)
        Text("Font scale: ${(fontScale * 100).toInt()}%")
        Slider(fontScale, { fontScale = it }, valueRange = 0.8f..1.4f)

        Text("Tools", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        EditorFeature.entries.forEach { feature ->
            SwitchRow(feature.name, feature in enabled) { on ->
                val next = if (on) enabled + feature else enabled - feature
                if (next.isNotEmpty()) enabled = next
            }
        }
    }
}

private val Accents = listOf(
    Color(0xFF3DD6F5), Color(0xFFFF7A00), Color(0xFF8B5CF6), Color(0xFF22C55E), Color(0xFFF43F5E), Color(0xFFFACC15),
)

private fun buildTheme(light: Boolean, accent: Color, radius: Float, fontScale: Float): CanvasImageTheme {
    val base = if (light) CanvasImageTheme.Light else CanvasImageTheme.Dark
    return base.copy(
        colors = base.colors.copy(accent = accent, onAccent = if (accent.luminance() > 0.45f) Color.Black else Color.White),
        shapes = CanvasImageShapes(small = (radius * 0.6f).dp, medium = radius.dp, large = (radius * 1.7f).dp),
        typography = CanvasImageTypography(scale = fontScale),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

private val FeatureSetSaver = Saver<Set<EditorFeature>, List<String>>(
    save = { set -> set.map { it.name } },
    restore = { names -> names.map { EditorFeature.valueOf(it) }.toSet() },
)
