package com.gitkmp.canvasimage

/** An exported image. [bytes] are encoded according to [format]. */
public class EditedImage(
    public val bytes: ByteArray,
    public val format: ExportFormat,
    public val width: Int,
    public val height: Int,
)

/** Reasons an editor session can fail. */
public sealed class CanvasImageError(public val message: String, public val cause: Throwable? = null) {
    /** The user denied a permission; [canRequestAgain] is false when it was permanently denied or restricted. */
    public class PermissionDenied(
        public val permission: Permission,
        public val canRequestAgain: Boolean,
    ) : CanvasImageError("Permission $permission denied")

    /** The requested source is not available on this device (e.g. no camera). */
    public class SourceUnavailable(public val source: ImageSource) :
        CanvasImageError("Image source $source is unavailable")

    /** The selected file could not be decoded as an image. */
    public class DecodeFailed(cause: Throwable? = null) : CanvasImageError("Failed to decode image", cause)

    /** Encoding or writing the edited image failed. */
    public class ExportFailed(cause: Throwable? = null) : CanvasImageError("Failed to export image", cause)

    /** Not enough memory to process the image at the requested size. */
    public class OutOfMemory(cause: Throwable? = null) : CanvasImageError("Insufficient memory", cause)

    public class Unknown(cause: Throwable? = null) : CanvasImageError(cause?.message ?: "Unknown error", cause)
}

/** Permissions the SDK may request, only when the matching feature is used. */
public enum class Permission { Camera }

/** Image acquisition sources. */
public enum class ImageSource { Gallery, Camera }

/** Outcome of an editor session delivered to the integrator. */
public sealed interface CanvasImageResult {
    public class Success(public val images: List<EditedImage>) : CanvasImageResult
    public data object Cancelled : CanvasImageResult
    public class Failure(public val error: CanvasImageError) : CanvasImageResult
}
