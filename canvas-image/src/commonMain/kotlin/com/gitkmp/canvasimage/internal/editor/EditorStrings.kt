package com.gitkmp.canvasimage.internal.editor

internal object EditorStrings {
    const val Cancel = "Cancel"
    const val Undo = "Undo"
    const val Redo = "Redo"
    const val Reset = "Reset all edits"
    const val Save = "Save"
    const val Loading = "Loading image"
    const val Rendering = "Updating preview"
    const val Exporting = "Saving image…"
    const val Preview = "Image preview"
    const val Dismiss = "Dismiss"

    const val ToolCrop = "Crop"
    const val ToolRotate = "Rotate"
    const val ToolFlip = "Flip"
    const val ToolResize = "Resize"
    const val ToolAdjust = "Adjust"
    const val ToolFilters = "Filters"
    const val ToolBlur = "Blur"
    const val ToolDraw = "Draw"
    const val ToolText = "Text"
    const val ToolShapes = "Shapes"
    const val ToolMarks = "Marks"
    const val Apply = "Apply"
    const val ResetCrop = "Reset"
    const val CropHint = "Drag and pinch the photo inside the frame"
    const val ShapeHint = "Drag and pinch the photo to choose what stays inside the shape"
    const val FreeformHint = "Drag the corners to crop"

    const val RotateLeft = "Rotate left"
    const val RotateRight = "Rotate right"
    const val FlipHorizontal = "Flip horizontal"
    const val FlipVertical = "Flip vertical"

    const val CropLeft = "Left"
    const val CropTop = "Top"
    const val CropRight = "Right"
    const val CropBottom = "Bottom"
    const val CropFreeform = "Freeform"
    const val CropOriginal = "Original"

    const val Brush = "Brush size"
    const val Eraser = "Eraser"
    const val Color = "Color"
    const val TextHint = "Enter text"
    const val AddText = "Add text"
    const val TextSize = "Text size"
    const val Bold = "Bold"

    const val Layers = "Layers"
    const val DeleteLayer = "Delete"
    const val HideLayer = "Hide"
    const val ShowLayer = "Show"
    const val LayerUp = "Up"
    const val LayerDown = "Down"
    const val DragHint = "Drag on the image to move the selected layer"

    const val ErrorDecode = "This image could not be opened."
    const val ErrorExport = "The image could not be saved. Please try again."
    const val ErrorMemory = "Not enough memory to process this image."
    const val ErrorGeneric = "Something went wrong."
}

/** Human-readable label for an enum constant, e.g. `BlackAndWhite` becomes "Black And White". */
internal val Enum<*>.label: String get() = name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
