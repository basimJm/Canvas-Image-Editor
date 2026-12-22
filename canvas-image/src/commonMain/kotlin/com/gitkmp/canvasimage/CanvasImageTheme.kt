package com.gitkmp.canvasimage

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Colour tokens of the editor. Every token can be overridden with [copy].
 *
 * @property background Screen background behind everything.
 * @property canvas Workspace behind the image being edited.
 * @property surface Tool panels and bars.
 * @property surfaceVariant Controls on a surface: chips, slider tracks, icon buttons.
 * @property accent Brand colour: primary actions, selected tools, sliders.
 * @property onAccent Content drawn on [accent].
 * @property content Primary text and icons.
 * @property contentMuted Secondary text and unselected icons.
 * @property outline Dividers and thin borders.
 * @property danger Errors and destructive actions.
 */
public class CanvasImageColors(
    public val background: Color,
    public val canvas: Color,
    public val surface: Color,
    public val surfaceVariant: Color,
    public val accent: Color,
    public val onAccent: Color,
    public val content: Color,
    public val contentMuted: Color,
    public val outline: Color,
    public val danger: Color,
) {
    /** Returns a copy with the given tokens replaced. */
    public fun copy(
        background: Color = this.background,
        canvas: Color = this.canvas,
        surface: Color = this.surface,
        surfaceVariant: Color = this.surfaceVariant,
        accent: Color = this.accent,
        onAccent: Color = this.onAccent,
        content: Color = this.content,
        contentMuted: Color = this.contentMuted,
        outline: Color = this.outline,
        danger: Color = this.danger,
    ): CanvasImageColors = CanvasImageColors(
        background, canvas, surface, surfaceVariant, accent, onAccent, content, contentMuted, outline, danger,
    )

    public companion object {
        /** Deep navy with a cyan accent, after the Photo Editor UI kit. */
        public val Dark: CanvasImageColors = CanvasImageColors(
            background = Color(0xFF000C1A),
            canvas = Color(0xFF00060F),
            surface = Color(0xFF06223F),
            surfaceVariant = Color(0xFF0C3358),
            accent = Color(0xFF3DD6F5),
            onAccent = Color(0xFF00212B),
            content = Color(0xFFF4F8FC),
            contentMuted = Color(0xFF8FA9C4),
            outline = Color(0xFF1B4268),
            danger = Color(0xFFFF6B7A),
        )

        /** Light counterpart of [Dark]. */
        public val Light: CanvasImageColors = CanvasImageColors(
            background = Color(0xFFF2F6FB),
            canvas = Color(0xFFE1E9F2),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFE6EEF7),
            accent = Color(0xFF0A8FB3),
            onAccent = Color(0xFFFFFFFF),
            content = Color(0xFF0A1B2E),
            contentMuted = Color(0xFF5B7390),
            outline = Color(0xFFCBD7E4),
            danger = Color(0xFFD6334A),
        )
    }
}

/** Corner radii used across the editor. */
public class CanvasImageShapes(
    public val small: Dp = 8.dp,
    public val medium: Dp = 14.dp,
    public val large: Dp = 24.dp,
) {
    /** Returns a copy with the given radii replaced. */
    public fun copy(small: Dp = this.small, medium: Dp = this.medium, large: Dp = this.large): CanvasImageShapes =
        CanvasImageShapes(small, medium, large)
}

/**
 * Typography tokens.
 *
 * @property fontFamily Font used by all editor text. Compose resource fonts can be supplied here.
 * @property scale Multiplier for every text size, in 0.8..1.4.
 */
public class CanvasImageTypography(
    public val fontFamily: FontFamily = FontFamily.Default,
    public val scale: Float = 1f,
) {
    init {
        require(scale in 0.8f..1.4f) { "scale must be in 0.8..1.4 but was $scale" }
    }

    /** Returns a copy with the given tokens replaced. */
    public fun copy(fontFamily: FontFamily = this.fontFamily, scale: Float = this.scale): CanvasImageTypography =
        CanvasImageTypography(fontFamily, scale)
}

/**
 * Complete visual configuration of the editor. Pass it through [CanvasImageConfig.Builder.theme].
 *
 * Start from [Dark] or [Light] and override what you need:
 * ```
 * theme = CanvasImageTheme.Dark.copy(colors = CanvasImageColors.Dark.copy(accent = Color(0xFFFF7A00)))
 * ```
 */
public class CanvasImageTheme(
    public val colors: CanvasImageColors = CanvasImageColors.Dark,
    public val shapes: CanvasImageShapes = CanvasImageShapes(),
    public val typography: CanvasImageTypography = CanvasImageTypography(),
    /** Whether [colors] are a dark palette; used to pick matching system-style defaults. */
    public val isDark: Boolean = true,
) {
    /** Returns a copy with the given tokens replaced. */
    public fun copy(
        colors: CanvasImageColors = this.colors,
        shapes: CanvasImageShapes = this.shapes,
        typography: CanvasImageTypography = this.typography,
        isDark: Boolean = this.isDark,
    ): CanvasImageTheme = CanvasImageTheme(colors, shapes, typography, isDark)

    public companion object {
        /** Dark navy theme (default). */
        public val Dark: CanvasImageTheme = CanvasImageTheme(CanvasImageColors.Dark, isDark = true)

        /** Light theme. */
        public val Light: CanvasImageTheme = CanvasImageTheme(CanvasImageColors.Light, isDark = false)
    }
}
