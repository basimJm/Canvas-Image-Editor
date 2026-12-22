package com.gitkmp.canvasimage.internal.acquisition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSBundle
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.writeToURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

@Composable
internal actual fun rememberImageSourceGateway(maxSelection: Int, onEvent: (GatewayEvent) -> Unit): ImageSourceGateway {
    val currentOnEvent by rememberUpdatedState(onEvent)
    return remember(maxSelection) { IosImageSourceGateway(maxSelection) { currentOnEvent(it) } }
}

@OptIn(ExperimentalForeignApi::class)
private class IosImageSourceGateway(
    private val maxSelection: Int,
    private val onEvent: (GatewayEvent) -> Unit,
) : ImageSourceGateway {
    // UIKit holds delegates weakly, so the gateway keeps them alive while a picker is presented.
    private var pickerDelegate: NSObject? = null

    override val isCameraAvailable: Boolean
        get() = UIImagePickerController.isSourceTypeAvailable(
            UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera,
        )

    override fun checkCameraPermission() {
        if (!hasCameraUsageDescription()) return reportMissingUsageDescription()
        onEvent(GatewayEvent.CameraPermissionChecked(cameraPermissionState()))
    }

    override fun requestCameraPermission() {
        if (!hasCameraUsageDescription()) return reportMissingUsageDescription()
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                val state = if (granted) PermissionState.Granted else cameraPermissionState()
                onEvent(GatewayEvent.CameraPermissionRequested(state))
            }
        }
    }

    override fun launchGallery() {
        val configuration = PHPickerConfiguration().apply {
            selectionLimit = maxSelection.toLong()
            filter = PHPickerFilter.imagesFilter
        }
        val picker = PHPickerViewController(configuration = configuration)
        val delegate = PhotoPickerDelegate { event ->
            pickerDelegate = null
            onEvent(event)
        }
        picker.delegate = delegate
        present(picker, delegate, ImageSource.Gallery)
    }

    override fun launchCamera() {
        if (!isCameraAvailable) return onEvent(GatewayEvent.Failed(CanvasImageError.SourceUnavailable(ImageSource.Camera)))
        val picker = UIImagePickerController().apply {
            sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
            allowsEditing = false
        }
        val delegate = CameraDelegate { event ->
            pickerDelegate = null
            onEvent(event)
        }
        picker.delegate = delegate
        present(picker, delegate, ImageSource.Camera)
    }

    override fun openAppSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }

    private fun present(controller: UIViewController, delegate: NSObject, source: ImageSource) {
        val presenter = topViewController()
        if (presenter == null) {
            onEvent(GatewayEvent.Failed(CanvasImageError.SourceUnavailable(source)))
            return
        }
        pickerDelegate = delegate
        presenter.presentViewController(controller, animated = true, completion = null)
    }

    private fun reportMissingUsageDescription() {
        onEvent(
            GatewayEvent.Failed(
                CanvasImageError.Unknown(
                    IllegalStateException("Add NSCameraUsageDescription to the host app's Info.plist to use the camera."),
                ),
            ),
        )
    }
}

private fun hasCameraUsageDescription(): Boolean =
    NSBundle.mainBundle.objectForInfoDictionaryKey("NSCameraUsageDescription") != null

private fun cameraPermissionState(): PermissionState =
    when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> PermissionState.Granted
        AVAuthorizationStatusNotDetermined -> PermissionState.Requestable
        AVAuthorizationStatusRestricted -> PermissionState.Restricted
        AVAuthorizationStatusDenied -> PermissionState.PermanentlyDenied
        else -> PermissionState.PermanentlyDenied
    }

private fun topViewController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
    val scene = scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive } ?: scenes.firstOrNull()
    val window = scene?.windows?.filterIsInstance<UIWindow>()?.firstOrNull { it.isKeyWindow() }
    var controller = window?.rootViewController
    while (controller?.presentedViewController != null) controller = controller.presentedViewController
    return controller
}

private class PhotoPickerDelegate(
    private val onDone: (GatewayEvent) -> Unit,
) : NSObject(), PHPickerViewControllerDelegateProtocol {

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        val results = didFinishPicking.filterIsInstance<PHPickerResult>()
        if (results.isEmpty()) return onDone(GatewayEvent.Cancelled)

        val copies = arrayOfNulls<Result<String>>(results.size)
        var remaining = results.size
        results.forEachIndexed { index, result ->
            // The provider's file is deleted when this handler returns, so it is copied synchronously.
            result.itemProvider.loadFileRepresentationForTypeIdentifier(IMAGE_TYPE) { url, error ->
                val copy = url?.let(::copyToTemporaryFile)
                    ?: Result.failure(IllegalStateException(error?.localizedDescription ?: "No image data"))
                dispatch_async(dispatch_get_main_queue()) {
                    copies[index] = copy
                    if (--remaining == 0) onDone(copies.toEvent())
                }
            }
        }
    }

    private fun Array<Result<String>?>.toEvent(): GatewayEvent {
        val failure = firstNotNullOfOrNull { it?.exceptionOrNull() }
        return if (failure != null) {
            GatewayEvent.Failed(CanvasImageError.DecodeFailed(failure))
        } else {
            GatewayEvent.Picked(mapNotNull { it?.getOrNull() }.map(::PickedImage))
        }
    }
}

private class CameraDelegate(
    private val onDone: (GatewayEvent) -> Unit,
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, null)
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        if (image == null) {
            return onDone(GatewayEvent.Failed(CanvasImageError.DecodeFailed()))
        }
        // JPEG encoding of a full-resolution capture is kept off the main thread.
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            val result = writeJpeg(image)
            dispatch_async(dispatch_get_main_queue()) {
                onDone(
                    result.fold(
                        onSuccess = { GatewayEvent.Picked(listOf(PickedImage(it))) },
                        onFailure = { GatewayEvent.Failed(CanvasImageError.DecodeFailed(it)) },
                    ),
                )
            }
        }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, null)
        onDone(GatewayEvent.Cancelled)
    }

    private fun writeJpeg(image: UIImage): Result<String> {
        val data = UIImageJPEGRepresentation(image, CAMERA_JPEG_QUALITY)
            ?: return Result.failure(IllegalStateException("JPEG encoding failed"))
        val destination = newTemporaryUrl("jpg")
        return if (data.writeToURL(destination, atomically = true)) {
            Result.success(checkNotNull(destination.absoluteString))
        } else {
            Result.failure(IllegalStateException("Could not write captured image"))
        }
    }
}

private const val IMAGE_TYPE = "public.image"
private const val CAMERA_JPEG_QUALITY = 0.95

// A failed directory creation surfaces as a copy/write failure of the file that follows.
@OptIn(ExperimentalForeignApi::class)
private fun newTemporaryUrl(extension: String): NSURL {
    val directory = NSTemporaryDirectory() + "canvasimage"
    NSFileManager.defaultManager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)
    return NSURL.fileURLWithPath("$directory/${NSUUID().UUIDString}.$extension")
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun copyToTemporaryFile(source: NSURL): Result<String> = memScoped {
    val destination = newTemporaryUrl(source.pathExtension?.takeIf { it.isNotEmpty() } ?: "img")
    val error = alloc<ObjCObjectVar<NSError?>>()
    if (NSFileManager.defaultManager.copyItemAtURL(source, destination, error.ptr)) {
        Result.success(checkNotNull(destination.absoluteString))
    } else {
        Result.failure(IllegalStateException(error.value?.localizedDescription ?: "Could not copy image"))
    }
}
