package com.gitkmp.canvasimage.internal.acquisition

import com.gitkmp.canvasimage.CanvasImageError
import com.gitkmp.canvasimage.ImageSource
import com.gitkmp.canvasimage.ImageSourceConfig
import com.gitkmp.canvasimage.internal.acquisition.AcquisitionState.Phase
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AcquisitionViewModelTest {

    private fun viewModel(config: ImageSourceConfig = ImageSourceConfig()) = AcquisitionViewModel(config)

    private fun AcquisitionViewModel.platform(event: GatewayEvent) =
        dispatch(AcquisitionIntent.FromPlatform(event))

    /** Closes the effect stream (as `onCleared` does) and returns everything emitted so far. */
    private suspend fun AcquisitionViewModel.effects(): List<AcquisitionEffect> {
        closeEffects()
        return effects.toList()
    }

    @Test
    fun galleryFlowDeliversPickedImages() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Gallery))
        assertEquals(Phase.Launching(ImageSource.Gallery), vm.state.value.phase)

        vm.platform(GatewayEvent.Picked(listOf(PickedImage("content://a"))))
        assertEquals(Phase.Idle, vm.state.value.phase)

        val effects = vm.effects()
        assertIs<AcquisitionEffect.LaunchGallery>(effects[0])
        val delivered = assertIs<AcquisitionEffect.Deliver>(effects[1]).outcome
        assertEquals("content://a", assertIs<AcquisitionOutcome.Picked>(delivered).images.single().uri)
    }

    @Test
    fun deliveredImagesAreCappedToMaxSelection() = runTest {
        val vm = viewModel(ImageSourceConfig(maxSelection = 2))
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Gallery))
        vm.platform(GatewayEvent.Picked(List(5) { PickedImage("u$it") }))

        val delivered = assertIs<AcquisitionEffect.Deliver>(vm.effects().last()).outcome
        assertEquals(2, assertIs<AcquisitionOutcome.Picked>(delivered).images.size)
    }

    @Test
    fun cancelledPickerReturnsToIdleWithoutDelivering() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Gallery))
        vm.platform(GatewayEvent.Cancelled)

        assertEquals(Phase.Idle, vm.state.value.phase)
        assertTrue(vm.effects().none { it is AcquisitionEffect.Deliver })
    }

    @Test
    fun cameraWithGrantedPermissionLaunchesCamera() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        assertEquals(Phase.CheckingPermission, vm.state.value.phase)
        vm.platform(GatewayEvent.CameraPermissionChecked(PermissionState.Granted))

        assertEquals(Phase.Launching(ImageSource.Camera), vm.state.value.phase)
        assertEquals(
            listOf(AcquisitionEffect.CheckCameraPermission, AcquisitionEffect.LaunchCamera),
            vm.effects(),
        )
    }

    @Test
    fun cameraWithNotRequiredPermissionLaunchesCamera() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        vm.platform(GatewayEvent.CameraPermissionChecked(PermissionState.NotRequired))
        assertEquals(Phase.Launching(ImageSource.Camera), vm.state.value.phase)
    }

    @Test
    fun requestablePermissionIsRequestedThenGrantedLaunchesCamera() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        vm.platform(GatewayEvent.CameraPermissionChecked(PermissionState.Requestable))
        assertEquals(Phase.RequestingPermission, vm.state.value.phase)
        vm.platform(GatewayEvent.CameraPermissionRequested(PermissionState.Granted))

        assertEquals(Phase.Launching(ImageSource.Camera), vm.state.value.phase)
        assertEquals(
            listOf(
                AcquisitionEffect.CheckCameraPermission,
                AcquisitionEffect.RequestCameraPermission,
                AcquisitionEffect.LaunchCamera,
            ),
            vm.effects(),
        )
    }

    @Test
    fun deniedPermissionBlocksAndAllowsRetry() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        vm.platform(GatewayEvent.CameraPermissionChecked(PermissionState.Requestable))
        vm.platform(GatewayEvent.CameraPermissionRequested(PermissionState.Requestable))
        assertEquals(Phase.PermissionBlocked(PermissionState.Requestable), vm.state.value.phase)

        vm.dispatch(AcquisitionIntent.MessageDismissed)
        assertEquals(Phase.Idle, vm.state.value.phase)
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        assertEquals(Phase.CheckingPermission, vm.state.value.phase)
    }

    @Test
    fun permanentlyDeniedAndRestrictedNeverLaunchCamera() = runTest {
        for (blocked in listOf(PermissionState.PermanentlyDenied, PermissionState.Restricted)) {
            val vm = viewModel()
            vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
            vm.platform(GatewayEvent.CameraPermissionChecked(blocked))
            assertEquals(Phase.PermissionBlocked(blocked), vm.state.value.phase)
            assertTrue(vm.effects().none { it == AcquisitionEffect.LaunchCamera || it == AcquisitionEffect.RequestCameraPermission })
        }
    }

    @Test
    fun openSettingsEmitsEffect() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.OpenSettingsClicked)
        assertEquals(listOf<AcquisitionEffect>(AcquisitionEffect.OpenAppSettings), vm.effects())
    }

    @Test
    fun platformFailureIsExposedInStateAndCanBeDismissed() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        vm.platform(GatewayEvent.Failed(CanvasImageError.SourceUnavailable(ImageSource.Camera)))
        assertIs<Phase.Failed>(vm.state.value.phase)

        vm.dispatch(AcquisitionIntent.MessageDismissed)
        assertEquals(Phase.Idle, vm.state.value.phase)
    }

    @Test
    fun disabledSourceIsIgnored() = runTest {
        val vm = viewModel(ImageSourceConfig(cameraEnabled = false))
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))
        assertEquals(Phase.Idle, vm.state.value.phase)
        assertTrue(vm.effects().isEmpty())
    }

    @Test
    fun repeatedSelectionWhileBusyIsIgnored() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Gallery))
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Gallery))
        vm.dispatch(AcquisitionIntent.SourceSelected(ImageSource.Camera))

        assertEquals(listOf<AcquisitionEffect>(AcquisitionEffect.LaunchGallery), vm.effects())
    }

    @Test
    fun staleEventsOutsideTheirPhaseAreIgnored() = runTest {
        val vm = viewModel()
        vm.platform(GatewayEvent.CameraPermissionRequested(PermissionState.Granted))
        vm.platform(GatewayEvent.Picked(listOf(PickedImage("x"))))
        assertEquals(Phase.Idle, vm.state.value.phase)
        assertTrue(vm.effects().isEmpty())
    }

    @Test
    fun closeRequestDeliversCancelled() = runTest {
        val vm = viewModel()
        vm.dispatch(AcquisitionIntent.CloseRequested)
        val delivered = assertIs<AcquisitionEffect.Deliver>(vm.effects().single()).outcome
        assertEquals(AcquisitionOutcome.Cancelled, delivered)
    }
}
