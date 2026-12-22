package com.gitkmp.canvasimage.internal.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.gitkmp.canvasimage.CanvasImageTheme

internal val LocalCanvasTheme = staticCompositionLocalOf { CanvasImageTheme.Dark }

/** Applies [theme] to everything inside: Material components pick it up through [MaterialTheme]. */
@Composable
internal fun CanvasImageThemeHost(theme: CanvasImageTheme, content: @Composable () -> Unit) {
    val colorScheme = remember(theme) {
        val c = theme.colors
        val base = if (theme.isDark) darkColorScheme() else lightColorScheme()
        base.copy(
            primary = c.accent,
            onPrimary = c.onAccent,
            primaryContainer = c.surfaceVariant,
            onPrimaryContainer = c.content,
            secondary = c.accent,
            onSecondary = c.onAccent,
            secondaryContainer = c.surfaceVariant,
            onSecondaryContainer = c.content,
            background = c.background,
            onBackground = c.content,
            surface = c.surface,
            onSurface = c.content,
            surfaceVariant = c.surfaceVariant,
            onSurfaceVariant = c.contentMuted,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.surfaceVariant,
            outline = c.outline,
            outlineVariant = c.outline,
            error = c.danger,
            onError = c.onAccent,
            errorContainer = c.danger.copy(alpha = 0.18f),
            onErrorContainer = c.danger,
        )
    }
    val shapes = remember(theme) {
        Shapes(
            extraSmall = RoundedCornerShape(theme.shapes.small / 2),
            small = RoundedCornerShape(theme.shapes.small),
            medium = RoundedCornerShape(theme.shapes.medium),
            large = RoundedCornerShape(theme.shapes.large),
            extraLarge = RoundedCornerShape(theme.shapes.large),
        )
    }
    val typography = remember(theme) { scaledTypography(theme) }
    CompositionLocalProvider(LocalCanvasTheme provides theme) {
        MaterialTheme(colorScheme = colorScheme, shapes = shapes, typography = typography, content = content)
    }
}

private fun scaledTypography(theme: CanvasImageTheme): Typography {
    val family = theme.typography.fontFamily
    val scale = theme.typography.scale
    fun TextStyle.themed() = copy(
        fontFamily = family,
        fontSize = fontSize.scaled(scale),
        lineHeight = lineHeight.scaled(scale),
    )
    val d = Typography()
    return Typography(
        displayLarge = d.displayLarge.themed(), displayMedium = d.displayMedium.themed(), displaySmall = d.displaySmall.themed(),
        headlineLarge = d.headlineLarge.themed(), headlineMedium = d.headlineMedium.themed(), headlineSmall = d.headlineSmall.themed(),
        titleLarge = d.titleLarge.themed(), titleMedium = d.titleMedium.themed(), titleSmall = d.titleSmall.themed(),
        bodyLarge = d.bodyLarge.themed(), bodyMedium = d.bodyMedium.themed(), bodySmall = d.bodySmall.themed(),
        labelLarge = d.labelLarge.themed(), labelMedium = d.labelMedium.themed(), labelSmall = d.labelSmall.themed(),
    )
}

private fun TextUnit.scaled(scale: Float): TextUnit = if (isSpecified) (value * scale).sp else this
