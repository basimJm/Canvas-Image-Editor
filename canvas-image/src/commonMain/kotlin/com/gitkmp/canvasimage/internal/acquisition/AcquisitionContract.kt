package com.gitkmp.canvasimage.internal.acquisition

import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource

/** Reference to an acquired image. Never holds pixel data, so large images stay cheap. */
internal class PickedImage(
    /** `content://` URI on Android, `file://` URL string on iOS. */
    val uri: String,
)

/** Platform-neutral view of a runtime permission. */
internal enum class PermissionState {
    /** The platform needs no runtime permission for this source. */
    NotRequired,
    Granted,

    /** Not granted, but the system will still show a prompt (or a retry is possible). */
    Requestable,

    /** The system will no longer prompt; the user must change it in Settings. */
    PermanentlyDenied,

    /** Blocked by device policy / parental controls (iOS). */
    Restricted,
}

/** Events reported by the platform layer back into the state machine. */
internal sealed interface GatewayEvent {
    class CameraPermissionChecked(val state: PermissionState) : GatewayEvent
    class CameraPermissionRequested(val state: PermissionState) : GatewayEvent
    class Picked(val images: List<PickedImage>) : GatewayEvent
    data object Cancelled : GatewayEvent
    class Failed(val error: CanvasImageError) : GatewayEvent
}

/**
 * Thin platform boundary. Implementations only talk to OS APIs and report back through
 * [GatewayEvent]s; they contain no decision logic.
 */
internal interface ImageSourceGateway {
    val isCameraAvailable: Boolean

    /** Reports [GatewayEvent.CameraPermissionChecked]. */
    fun checkCameraPermission()

    /** Reports [GatewayEvent.CameraPermissionRequested]. */
    fun requestCameraPermission()

    /** Reports [GatewayEvent.Picked], [GatewayEvent.Cancelled] or [GatewayEvent.Failed]. */
    fun launchGallery()

    /** Reports [GatewayEvent.Picked], [GatewayEvent.Cancelled] or [GatewayEvent.Failed]. */
    fun launchCamera()

    fun openAppSettings()
}

/** Terminal outcome of the acquisition step. */
internal sealed interface AcquisitionOutcome {
    class Picked(val images: List<PickedImage>) : AcquisitionOutcome
    data object Cancelled : AcquisitionOutcome
}

internal data class AcquisitionState(
    val phase: Phase = Phase.Idle,
) {
    sealed interface Phase {
        data object Idle : Phase
        data object CheckingPermission : Phase
        data object RequestingPermission : Phase
        data class Launching(val source: ImageSource) : Phase
        data class PermissionBlocked(val permission: PermissionState) : Phase
        data class Failed(val error: CanvasImageError) : Phase
    }

    val isBusy: Boolean
        get() = phase is Phase.CheckingPermission || phase is Phase.RequestingPermission || phase is Phase.Launching
}

internal sealed interface AcquisitionIntent {
    class SourceSelected(val source: ImageSource) : AcquisitionIntent
    class FromPlatform(val event: GatewayEvent) : AcquisitionIntent
    data object OpenSettingsClicked : AcquisitionIntent
    data object MessageDismissed : AcquisitionIntent
    data object CloseRequested : AcquisitionIntent
}

internal sealed interface AcquisitionEffect {
    data object CheckCameraPermission : AcquisitionEffect
    data object RequestCameraPermission : AcquisitionEffect
    data object LaunchGallery : AcquisitionEffect
    data object LaunchCamera : AcquisitionEffect
    data object OpenAppSettings : AcquisitionEffect
    class Deliver(val outcome: AcquisitionOutcome) : AcquisitionEffect
}
