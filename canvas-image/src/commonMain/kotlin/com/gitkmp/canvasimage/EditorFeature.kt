package com.gitkmp.canvasimage

/**
 * Independently toggleable editor capabilities.
 *
 * Disabled features are hidden from the editor UI and rejected by the editing engine.
 */
public enum class EditorFeature {
    Crop,
    Rotate,
    Flip,
    Resize,
    Adjustments,
    Filters,
    Blur,
    Drawing,
    Text,
    Stickers,
    ImageOverlays,
    /** Cut the image to a shape (circle, heart, star, …) by dragging and zooming it inside the frame. */
    Shapes,
}
