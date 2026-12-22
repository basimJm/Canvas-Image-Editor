package com.gitkmp.canvasimage.internal.acquisition

import com.gitkmp.canvasimage.ImageSource
import com.gitkmp.canvasimage.ImageSourceConfig
import com.gitkmp.canvasimage.internal.acquisition.AcquisitionState.Phase
import com.gitkmp.canvasimage.internal.mvi.MviViewModel

internal class AcquisitionViewModel(
    private val config: ImageSourceConfig,
) : MviViewModel<AcquisitionState, AcquisitionIntent, AcquisitionEffect>(AcquisitionState()) {

    override fun reduce(state: AcquisitionState, intent: AcquisitionIntent): AcquisitionState =
        when (intent) {
            is AcquisitionIntent.SourceSelected -> reduceSourceSelected(state, intent.source)
            is AcquisitionIntent.FromPlatform -> reducePlatformEvent(state, intent.event)
            AcquisitionIntent.MessageDismissed ->
                if (state.phase is Phase.PermissionBlocked || state.phase is Phase.Failed) {
                    state.copy(phase = Phase.Idle)
                } else {
                    state
                }
            AcquisitionIntent.OpenSettingsClicked,
            AcquisitionIntent.CloseRequested -> state
        }

    private fun reduceSourceSelected(state: AcquisitionState, source: ImageSource): AcquisitionState {
        if (state.isBusy || !isEnabled(source)) return state
        return state.copy(
            phase = when (source) {
                ImageSource.Gallery -> Phase.Launching(ImageSource.Gallery)
                ImageSource.Camera -> Phase.CheckingPermission
            },
        )
    }

    private fun reducePlatformEvent(state: AcquisitionState, event: GatewayEvent): AcquisitionState {
        val phase = state.phase
        return when (event) {
            is GatewayEvent.CameraPermissionChecked ->
                if (phase is Phase.CheckingPermission) {
                    state.copy(
                        phase = if (event.state == PermissionState.Requestable) {
                            Phase.RequestingPermission
                        } else {
                            afterPermission(event.state)
                        },
                    )
                } else {
                    state
                }
            is GatewayEvent.CameraPermissionRequested ->
                if (phase is Phase.RequestingPermission) state.copy(phase = afterPermission(event.state)) else state
            is GatewayEvent.Picked,
            GatewayEvent.Cancelled -> if (phase is Phase.Launching) state.copy(phase = Phase.Idle) else state
            is GatewayEvent.Failed -> if (state.isBusy) state.copy(phase = Phase.Failed(event.error)) else state
        }
    }

    private fun afterPermission(permission: PermissionState): Phase = when (permission) {
        PermissionState.Granted,
        PermissionState.NotRequired -> Phase.Launching(ImageSource.Camera)
        PermissionState.Requestable,
        PermissionState.PermanentlyDenied,
        PermissionState.Restricted -> Phase.PermissionBlocked(permission)
    }

    override fun handle(intent: AcquisitionIntent, previous: AcquisitionState, newState: AcquisitionState) {
        when (intent) {
            AcquisitionIntent.OpenSettingsClicked -> emit(AcquisitionEffect.OpenAppSettings)
            AcquisitionIntent.CloseRequested -> emit(AcquisitionEffect.Deliver(AcquisitionOutcome.Cancelled))
            is AcquisitionIntent.SourceSelected,
            is AcquisitionIntent.FromPlatform -> handleTransition(intent, previous, newState)
            AcquisitionIntent.MessageDismissed -> Unit
        }
    }

    private fun handleTransition(intent: AcquisitionIntent, previous: AcquisitionState, newState: AcquisitionState) {
        val event = (intent as? AcquisitionIntent.FromPlatform)?.event
        if (event is GatewayEvent.Picked && previous.phase is Phase.Launching) {
            val images = event.images.take(config.maxSelection)
            if (images.isNotEmpty()) emit(AcquisitionEffect.Deliver(AcquisitionOutcome.Picked(images)))
            return
        }
        if (previous.phase == newState.phase) return
        when (val phase = newState.phase) {
            Phase.CheckingPermission -> emit(AcquisitionEffect.CheckCameraPermission)
            Phase.RequestingPermission -> emit(AcquisitionEffect.RequestCameraPermission)
            is Phase.Launching -> emit(
                when (phase.source) {
                    ImageSource.Gallery -> AcquisitionEffect.LaunchGallery
                    ImageSource.Camera -> AcquisitionEffect.LaunchCamera
                },
            )
            Phase.Idle,
            is Phase.PermissionBlocked,
            is Phase.Failed -> Unit
        }
    }

    private fun isEnabled(source: ImageSource): Boolean = when (source) {
        ImageSource.Gallery -> config.galleryEnabled
        ImageSource.Camera -> config.cameraEnabled
    }
}
