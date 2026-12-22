package com.gitkmp.canvasimage.internal.acquisition

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource
import java.io.File
import java.io.IOException
import java.util.UUID

@Composable
internal actual fun rememberImageSourceGateway(maxSelection: Int, onEvent: (GatewayEvent) -> Unit): ImageSourceGateway {
    val context = LocalContext.current
    val currentOnEvent by rememberUpdatedState(onEvent)
    var pendingCameraUri by rememberSaveable { mutableStateOf<String?>(null) }

    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        currentOnEvent(uri.toPickEvent())
    }
    val multiPickerLimit = remember(context, maxSelection) { clampToSystemLimit(context, maxSelection).coerceAtLeast(2) }
    val multiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(multiPickerLimit),
    ) { uris -> currentOnEvent(uris.toPickEvent()) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        currentOnEvent(
            if (success && uri != null) {
                GatewayEvent.Picked(listOf(PickedImage(uri)))
            } else {
                deleteCameraFile(context, uri)
                GatewayEvent.Cancelled
            },
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        currentOnEvent(GatewayEvent.CameraPermissionRequested(cameraPermissionAfterRequest(context, granted)))
    }

    return remember(context, maxSelection) {
        AndroidImageSourceGateway(
            context = context,
            onEvent = { currentOnEvent(it) },
            startGallery = {
                if (maxSelection <= 1) singlePicker.launch(imageOnlyRequest()) else multiPicker.launch(imageOnlyRequest())
            },
            startCamera = { uri ->
                pendingCameraUri = uri.toString()
                cameraLauncher.launch(uri)
            },
            startPermissionRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        )
    }
}

private class AndroidImageSourceGateway(
    private val context: Context,
    private val onEvent: (GatewayEvent) -> Unit,
    private val startGallery: () -> Unit,
    private val startCamera: (Uri) -> Unit,
    private val startPermissionRequest: () -> Unit,
) : ImageSourceGateway {

    override val isCameraAvailable: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    override fun checkCameraPermission() {
        onEvent(GatewayEvent.CameraPermissionChecked(currentCameraPermission(context)))
    }

    override fun requestCameraPermission() = startPermissionRequest()

    override fun launchGallery() = guarded(ImageSource.Gallery) { startGallery() }

    override fun launchCamera() = guarded(ImageSource.Camera) {
        val file = newCameraFile(context)
        val uri = CameraFileProvider.uriFor(context.packageName, file)
        startCamera(uri)
    }

    override fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            onEvent(GatewayEvent.Failed(CanvasImageError.Unknown(e)))
        }
    }

    private inline fun guarded(source: ImageSource, block: () -> Unit) {
        try {
            block()
        } catch (e: ActivityNotFoundException) {
            onEvent(GatewayEvent.Failed(CanvasImageError.SourceUnavailable(source)))
        } catch (e: IOException) {
            onEvent(GatewayEvent.Failed(CanvasImageError.Unknown(e)))
        } catch (e: SecurityException) {
            onEvent(GatewayEvent.Failed(CanvasImageError.Unknown(e)))
        }
    }
}

@SuppressLint("NewApi")
private fun clampToSystemLimit(context: Context, requested: Int): Int =
    if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
        minOf(requested, MediaStore.getPickImagesMaxLimit())
    } else {
        requested
    }


private fun imageOnlyRequest() =
    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

private fun Uri?.toPickEvent(): GatewayEvent =
    if (this == null) GatewayEvent.Cancelled else GatewayEvent.Picked(listOf(PickedImage(toString())))

private fun List<Uri>.toPickEvent(): GatewayEvent =
    if (isEmpty()) GatewayEvent.Cancelled else GatewayEvent.Picked(map { PickedImage(it.toString()) })

/** The SDK does not declare CAMERA; a runtime grant is only required if the host app declares it. */
private fun hostDeclaresCameraPermission(context: Context): Boolean {
    val packageManager = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        )
    } else {
        @Suppress("DEPRECATION") // Only available overload below API 33.
        packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
    }
    return info.requestedPermissions?.contains(Manifest.permission.CAMERA) == true
}

private fun currentCameraPermission(context: Context): PermissionState = when {
    !hostDeclaresCameraPermission(context) -> PermissionState.NotRequired
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED ->
        PermissionState.Granted
    else -> PermissionState.Requestable
}

/** A denial without a rationale after a request means the system will not prompt again. */
private fun cameraPermissionAfterRequest(context: Context, granted: Boolean): PermissionState {
    if (granted) return PermissionState.Granted
    val activity = context.findActivity()
    val canAskAgain = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
    return if (canAskAgain) PermissionState.Requestable else PermissionState.PermanentlyDenied
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun newCameraFile(context: Context): File {
    val dir = File(context.cacheDir, "canvasimage").apply { mkdirs() }
    return File.createTempFile("camera_${UUID.randomUUID()}", ".jpg", dir)
}

private fun deleteCameraFile(context: Context, uri: String?) {
    val name = uri?.let { Uri.parse(it).lastPathSegment } ?: return
    File(File(context.cacheDir, "canvasimage"), name).delete()
}
