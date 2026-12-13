package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.SettingsInputHdmi
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import com.example.R
import com.example.data.model.InputTransportMode
import com.example.data.model.StreamPreferences
import com.example.hardware.ShadowCastAudioState
import com.example.hardware.ShadowCastHardwareStatus
import com.example.input.BluetoothHidUiState
import com.example.input.DirectInputRouter
import com.example.input.HidKeyMapper
import com.example.ui.components.ControllerPinAuthState
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FaultCoral
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryAmber

@Composable
fun PlayStageScreen(
    isShadowCastActive: Boolean,
    isFullscreen: Boolean,
    isPointerLocked: Boolean,
    shadowCastStatus: ShadowCastHardwareStatus,
    shadowCastAudioState: ShadowCastAudioState,
    isShadowCastAudioMuted: Boolean,
    controllerPinAuthState: ControllerPinAuthState,
    activeTransport: InputTransportMode,
    bluetoothHidState: BluetoothHidUiState,
    cableConnectedEndpoint: String?,
    lastTelemetry: String,
    preferences: StreamPreferences,
    inputRouter: DirectInputRouter,
    onSetShadowCastActive: (Boolean) -> Unit,
    onStartShadowCastAudio: () -> Unit,
    onToggleShadowCastAudioMute: () -> Unit,
    onSetFullscreen: (Boolean) -> Unit,
    onSetPointerLocked: (Boolean) -> Unit,
    onToggleVideoFill: () -> Unit,
    onRescanShadowCast: () -> Unit,
    onOpenPinPairingDialog: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenSetup: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showHud by remember(preferences.showHudByDefault) { mutableStateOf(preferences.showHudByDefault) }
    var showQuickKeys by remember { mutableStateOf(false) }
    var showVirtualPad by remember(preferences.showVirtualGamepad) { mutableStateOf(preferences.showVirtualGamepad) }
    var selectedCameraIndex by remember { mutableIntStateOf(0) }
    var detectedCameraCount by remember { mutableIntStateOf(0) }
    var activeCameraLabel by remember { mutableStateOf("ShadowCast USB") }
    var pointerHostView by remember { mutableStateOf<View?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            onStartShadowCastAudio()
        } else {
            onNotify("Audio capture permission is needed to play ShadowCast USB HDMI sound.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            onSetShadowCastActive(true)
            if (hasAudioPermission) {
                onStartShadowCastAudio()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            onNotify("Camera permission is needed to view your GENKI ShadowCast USB HDMI feed.")
        }
    }

    // Keep Chromebook display awake during active ShadowCast play
    DisposableEffect(isShadowCastActive, preferences.keepScreenAwake) {
        val window = (context as? Activity)?.window
        if (isShadowCastActive && preferences.keepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(enabled = isPointerLocked || isFullscreen) {
        when {
            isPointerLocked -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    pointerHostView?.releasePointerCapture()
                }
                onSetPointerLocked(false)
            }
            isFullscreen -> onSetFullscreen(false)
        }
    }

    val (linkLabel, linkColor, isLinked) = when (activeTransport) {
        InputTransportMode.BLUETOOTH_HID -> when (bluetoothHidState) {
            is BluetoothHidUiState.Connected -> Triple("BT HID • ${bluetoothHidState.hostName}", SignalEmerald, true)
            is BluetoothHidUiState.Connecting -> Triple("BT HID • Connecting…", TelemetryAmber, false)
            is BluetoothHidUiState.Ready -> Triple("BT HID • Ready to Pair", TelemetryAmber, false)
            else -> Triple("BT HID • Not Linked", FaultCoral, false)
        }
        InputTransportMode.DIRECT_CABLE_UDP -> {
            if (cableConnectedEndpoint != null) {
                Triple("Cable • $cableConnectedEndpoint", SignalEmerald, true)
            } else {
                Triple("Cable • Not Linked", FaultCoral, false)
            }
        }
    }

    fun startShadowCast() {
        if (hasCameraPermission) {
            onSetShadowCastActive(true)
            if (hasAudioPermission) {
                onStartShadowCastAudio()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun handleAudioControlTap() {
        if (!hasAudioPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        when (shadowCastAudioState) {
            is ShadowCastAudioState.Active -> onToggleShadowCastAudioMute()
            is ShadowCastAudioState.Stopped, is ShadowCastAudioState.Unavailable -> onStartShadowCastAudio()
        }
    }

    fun togglePointerLock() {
        val hostView = pointerHostView ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (isPointerLocked) {
                hostView.releasePointerCapture()
                onSetPointerLocked(false)
            } else {
                hostView.requestFocus()
                hostView.requestPointerCapture()
                onSetPointerLocked(true)
                onNotify("Mouse & keyboard locked to Steam Machine. Press Esc twice to unlock.")
            }
        } else {
            hostView.requestFocus()
            onNotify("Keyboard focus active. Drag on video to move cursor.")
        }
    }

    if (!isShadowCastActive) {
        PlayReadyStage(
            linkLabel = linkLabel,
            linkColor = linkColor,
            isLinked = isLinked,
            activeTransport = activeTransport,
            shadowCastStatus = shadowCastStatus,
            hasCameraPermission = hasCameraPermission,
            hasAudioPermission = hasAudioPermission,
            controllerPinAuthState = controllerPinAuthState,
            onStartShadowCast = { startShadowCast() },
            onRequestCameraPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
            onRequestAudioPermission = { audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onRescanShadowCast = onRescanShadowCast,
            onOpenPinPairingDialog = onOpenPinPairingDialog,
            onOpenConnect = onOpenConnect,
            onOpenSetup = onOpenSetup,
            modifier = modifier
        )
        return
    }

    // Active Live ShadowCast Full-Viewport Stage (1080p60 tuned)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (hasCameraPermission) {
            ShadowCastCameraSurface(
                cameraIndex = selectedCameraIndex,
                fillScreen = preferences.videoFillScreen,
                onCamerasDetected = { count, label ->
                    detectedCameraCount = count
                    activeCameraLabel = label
                },
                modifier = if (preferences.videoFillScreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            )
        }

        // Transparent ChromeOS Pointer-Capture & Physical Keyboard Overlay
        PointerCaptureInputLayer(
            inputRouter = inputRouter,
            isPointerLocked = isPointerLocked,
            onViewReady = { view -> pointerHostView = view },
            onPointerLockChanged = onSetPointerLocked,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isPointerLocked) {
                    if (!isPointerLocked) {
                        detectTapGestures(
                            onTap = {
                                pointerHostView?.requestFocus()
                                inputRouter.sendMouseClick(1)
                            },
                            onDoubleTap = {
                                togglePointerLock()
                            }
                        )
                    }
                }
                .pointerInput(isPointerLocked) {
                    if (!isPointerLocked) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            inputRouter.sendRelativeMouse(dragAmount.x, dragAmount.y)
                        }
                    }
                }
                .testTag("shadowcast_input_surface")
        )

        // Top Floating HUD Pill (Auto-collapsible)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            AnimatedVisibility(
                visible = showHud,
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Surface(
                    color = ObsidianVoid.copy(alpha = 0.86f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Link Status Pill (tap to open Connect)
                        Surface(
                            onClick = onOpenConnect,
                            shape = RoundedCornerShape(999.dp),
                            color = linkColor.copy(alpha = 0.16f),
                            modifier = Modifier.testTag("hud_link_status_pill")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(linkColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = linkLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = linkColor
                                )
                            }
                        }

                        // Pointer Lock Toggle
                        FilledTonalButton(
                            onClick = { togglePointerLock() },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isPointerLocked) SignalEmerald.copy(alpha = 0.22f)
                                else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (isPointerLocked) SignalEmerald else ElectricCyan
                            ),
                            modifier = Modifier.testTag("hud_pointer_lock_button")
                        ) {
                            Icon(
                                imageVector = if (isPointerLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (isPointerLocked) R.string.action_unlock_pointer else R.string.action_lock_pointer
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        // USB Video Source Switcher
                        if (detectedCameraCount > 1) {
                            OutlinedButton(
                                onClick = { selectedCameraIndex = (selectedCameraIndex + 1) % detectedCameraCount },
                                modifier = Modifier.testTag("hud_switch_camera_button")
                            ) {
                                Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(activeCameraLabel, style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = activeCameraLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // ShadowCast USB HDMI Sound Control
                        val audioLabel = when {
                            !hasAudioPermission -> "Enable Sound"
                            shadowCastAudioState is ShadowCastAudioState.Active && !isShadowCastAudioMuted -> "Sound ON"
                            shadowCastAudioState is ShadowCastAudioState.Active && isShadowCastAudioMuted -> "Muted"
                            else -> "Retry Sound"
                        }
                        val audioColor = when {
                            !hasAudioPermission -> TelemetryAmber
                            shadowCastAudioState is ShadowCastAudioState.Active && !isShadowCastAudioMuted -> SignalEmerald
                            else -> FaultCoral
                        }
                        FilledTonalButton(
                            onClick = { handleAudioControlTap() },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = audioColor.copy(alpha = 0.16f),
                                contentColor = audioColor
                            ),
                            modifier = Modifier.testTag("hud_shadowcast_audio_button")
                        ) {
                            Icon(
                                imageVector = if (isShadowCastAudioMuted || !hasAudioPermission) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = audioLabel,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(audioLabel, style = MaterialTheme.typography.labelMedium)
                        }

                        // Quick Keys Toggle
                        IconButton(
                            onClick = { showQuickKeys = !showQuickKeys },
                            modifier = Modifier.testTag("hud_quick_keys_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Keyboard,
                                contentDescription = stringResource(R.string.action_quick_keys),
                                tint = if (showQuickKeys) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Fit / Fill Aspect Ratio Toggle
                        IconButton(
                            onClick = onToggleVideoFill,
                            modifier = Modifier.testTag("hud_aspect_toggle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AspectRatio,
                                contentDescription = stringResource(R.string.action_toggle_fit),
                                tint = if (preferences.videoFillScreen) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Virtual Gamepad Toggle
                        IconButton(
                            onClick = { showVirtualPad = !showVirtualPad },
                            modifier = Modifier.testTag("hud_virtual_pad_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VideogameAsset,
                                contentDescription = stringResource(R.string.action_toggle_gamepad),
                                tint = if (showVirtualPad) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Fullscreen Toggle
                        IconButton(
                            onClick = { onSetFullscreen(!isFullscreen) },
                            modifier = Modifier.testTag("hud_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                contentDescription = stringResource(R.string.action_toggle_fullscreen),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // Stop Video
                        IconButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    pointerHostView?.releasePointerCapture()
                                }
                                onSetPointerLocked(false)
                                onSetShadowCastActive(false)
                            },
                            modifier = Modifier.testTag("hud_stop_video_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_stop_shadowcast),
                                tint = FaultCoral
                            )
                        }
                    }
                }
            }

            // Always-accessible HUD visibility button in top-right corner
            Surface(
                color = ObsidianVoid.copy(alpha = 0.78f),
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                IconButton(
                    onClick = { showHud = !showHud },
                    modifier = Modifier.testTag("hud_collapse_toggle_button")
                ) {
                    Icon(
                        imageVector = if (showHud) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(R.string.action_toggle_hud),
                        tint = ElectricCyan
                    )
                }
            }
        }

        // Collapsible Quick Game Keys & Mouse Click Bar
        AnimatedVisibility(
            visible = showQuickKeys && showHud,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showVirtualPad) 186.dp else 54.dp, start = 16.dp, end = 16.dp)
        ) {
            Surface(
                color = ObsidianVoid.copy(alpha = 0.88f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StageQuickChip("ESC") { inputRouter.sendQuickShortcut("ESC", 0x29, 0, "Escape") }
                    StageQuickChip("TAB") { inputRouter.sendQuickShortcut("TAB", 0x2B, 0, "Tab") }
                    StageQuickChip("ALT+TAB") {
                        inputRouter.sendQuickShortcut("ALT+TAB", 0x2B, HidKeyMapper.MOD_LEFT_ALT, "Alt+Tab")
                    }
                    StageQuickChip("STEAM / WIN") {
                        inputRouter.sendQuickShortcut("SUPER", 0x00, HidKeyMapper.MOD_LEFT_META, "Super_L")
                    }
                    StageQuickChip("ENTER") { inputRouter.sendQuickShortcut("ENTER", 0x28, 0, "Return") }
                    StageQuickChip("F11") { inputRouter.sendQuickShortcut("F11", 0x44, 0, "F11") }
                    StageQuickChip("LEFT CLICK") { inputRouter.sendMouseClick(1) }
                    StageQuickChip("RIGHT CLICK") { inputRouter.sendMouseClick(3) }
                }
            }
        }

        // Optional Virtual Gamepad Overlay for touchscreen play
        AnimatedVisibility(
            visible = showVirtualPad,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            StageVirtualGamepad(inputRouter = inputRouter)
        }

        // Subtle live telemetry pill at bottom-left when HUD is open
        AnimatedVisibility(
            visible = showHud && !showVirtualPad,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Surface(
                color = ObsidianVoid.copy(alpha = 0.78f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    text = lastTelemetry,
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun PlayReadyStage(
    linkLabel: String,
    linkColor: Color,
    isLinked: Boolean,
    activeTransport: InputTransportMode,
    shadowCastStatus: ShadowCastHardwareStatus,
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    controllerPinAuthState: ControllerPinAuthState,
    onStartShadowCast: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRescanShadowCast: () -> Unit,
    onOpenPinPairingDialog: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPinAuthenticated = controllerPinAuthState is ControllerPinAuthState.Authenticated
    val controllerReady = isLinked || isPinAuthenticated

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (shadowCastStatus.isDetected) SignalEmerald.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 860.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Hero hardware render banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_streaming_hero_1797096727212),
                        contentDescription = "Steam Machine connected directly beside Chromebook",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        ObsidianVoid.copy(alpha = 0.3f),
                                        ObsidianVoid.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.play_hero_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Surface(
                            onClick = onOpenConnect,
                            color = ObsidianVoid.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, linkColor.copy(alpha = 0.6f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(linkColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = linkLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = linkColor
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.play_hero_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.play_hero_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Live ShadowCast Auto-Detection & Easy 3-Step Setup Panel
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Live USB Hardware Detection Banner
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = if (shadowCastStatus.isDetected) SignalEmerald.copy(alpha = 0.12f) else ObsidianVoid,
                        border = BorderStroke(
                            1.dp,
                            if (shadowCastStatus.isDetected) SignalEmerald.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shadowcast_detection_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (shadowCastStatus.isDetected) Icons.Filled.CheckCircle else Icons.Filled.Usb,
                                    contentDescription = null,
                                    tint = if (shadowCastStatus.isDetected) SignalEmerald else ElectricCyan,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = shadowCastStatus.primaryDeviceName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (shadowCastStatus.isDetected) SignalEmerald else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = shadowCastStatus.detailLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onRescanShadowCast,
                                modifier = Modifier.testTag("rescan_shadowcast_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Scan USB")
                            }
                        }
                    }

                    // Primary Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onStartShadowCast,
                            modifier = Modifier
                                .weight(1.3f)
                                .height(50.dp)
                                .testTag("start_shadowcast_video_button")
                        ) {
                            Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (shadowCastStatus.isDetected) {
                                    "Launch ShadowCast Now"
                                } else {
                                    stringResource(R.string.action_start_shadowcast)
                                }
                            )
                        }

                        FilledTonalButton(
                            onClick = onOpenPinPairingDialog,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("play_pin_pair_button")
                        ) {
                            Icon(Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isPinAuthenticated) "PIN Authenticated" else "PIN Pair")
                        }
                    }

                    // Easy 3-Step Live ShadowCast Setup Checklist
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PlaySetupCheckCard(
                            icon = Icons.Filled.SettingsInputHdmi,
                            title = "1. ShadowCast USB",
                            subtitle = if (shadowCastStatus.isDetected) "Detected & ready" else "Steam HDMI -> USB-C",
                            isComplete = shadowCastStatus.isDetected,
                            onClick = onRescanShadowCast,
                            modifier = Modifier.weight(1f)
                        )
                        PlaySetupCheckCard(
                            icon = Icons.Filled.Videocam,
                            title = "2. Video + Sound",
                            subtitle = when {
                                hasCameraPermission && hasAudioPermission -> "1080p60 + USB audio ready"
                                hasCameraPermission -> "Video OK • tap for HDMI sound"
                                else -> "Tap to allow video & sound"
                            },
                            isComplete = hasCameraPermission && hasAudioPermission,
                            onClick = {
                                if (!hasCameraPermission) {
                                    onRequestCameraPermission()
                                } else {
                                    onRequestAudioPermission()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        PlaySetupCheckCard(
                            icon = if (activeTransport == InputTransportMode.BLUETOOTH_HID) {
                                Icons.Filled.BluetoothConnected
                            } else {
                                Icons.Filled.Link
                            },
                            title = "3. Controller Link",
                            subtitle = if (controllerReady) "Authenticated & ready" else "Tap to pair keys",
                            isComplete = controllerReady,
                            onClick = onOpenConnect,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = onOpenConnect,
                            modifier = Modifier.testTag("play_open_connect_button")
                        ) {
                            Icon(
                                imageVector = if (activeTransport == InputTransportMode.BLUETOOTH_HID) {
                                    Icons.Filled.BluetoothConnected
                                } else {
                                    Icons.Filled.Cable
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isLinked) "Controller Linked" else "Controller Hub")
                        }

                        OutlinedButton(
                            onClick = onOpenSetup,
                            modifier = Modifier.testTag("play_setup_guide_button")
                        ) {
                            Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Steam App & Cable Guide")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaySetupCheckCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isComplete: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (isComplete) SignalEmerald.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (isComplete) SignalEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isComplete) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (isComplete) SignalEmerald else ElectricCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isComplete) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Native Android View overlay enabling ChromeOS/Android 8+ Pointer Capture (View.requestPointerCapture)
 * for infinite relative 3D/desktop mouse movement + physical Chromebook keyboard interception.
 */
@Composable
private fun PointerCaptureInputLayer(
    inputRouter: DirectInputRouter,
    isPointerLocked: Boolean,
    onViewReady: (View) -> Unit,
    onPointerLockChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var lastEscTapMs by remember { mutableLongStateOf(0L) }

    AndroidView(
        factory = { ctx ->
            object : View(ctx) {
                override fun onPointerCaptureChange(hasCapture: Boolean) {
                    super.onPointerCaptureChange(hasCapture)
                    onPointerLockChanged(hasCapture)
                }
            }.apply {
                isFocusable = true
                isFocusableInTouchMode = true

                setOnKeyListener { v, keyCode, event ->
                    val pressed = event.action == KeyEvent.ACTION_DOWN
                    val released = event.action == KeyEvent.ACTION_UP
                    if (!pressed && !released) return@setOnKeyListener false

                    // Double-tap Esc cleanly releases pointer capture back to ChromeOS
                    if (pressed && keyCode == KeyEvent.KEYCODE_ESCAPE && event.repeatCount == 0) {
                        val now = System.currentTimeMillis()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasPointerCapture() &&
                            now - lastEscTapMs <= 450L
                        ) {
                            v.releasePointerCapture()
                            onPointerLockChanged(false)
                            lastEscTapMs = 0L
                            return@setOnKeyListener true
                        }
                        lastEscTapMs = now
                    }
                    inputRouter.sendKey(keyCode, pressed)
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setOnCapturedPointerListener { _, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_MOVE -> {
                                val dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
                                    .let { if (it != 0f) it else event.x }
                                val dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
                                    .let { if (it != 0f) it else event.y }
                                inputRouter.sendRelativeMouse(dx, dy)
                                true
                            }
                            MotionEvent.ACTION_BUTTON_PRESS -> {
                                val btn = mapMotionButton(event.actionButton)
                                inputRouter.sendMouseButton(btn, true)
                                true
                            }
                            MotionEvent.ACTION_BUTTON_RELEASE -> {
                                val btn = mapMotionButton(event.actionButton)
                                inputRouter.sendMouseButton(btn, false)
                                true
                            }
                            MotionEvent.ACTION_DOWN -> {
                                inputRouter.sendMouseButton(1, true)
                                true
                            }
                            MotionEvent.ACTION_UP -> {
                                inputRouter.sendMouseButton(1, false)
                                true
                            }
                            MotionEvent.ACTION_SCROLL -> {
                                val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                                if (vScroll > 0f) inputRouter.sendScroll(1)
                                else if (vScroll < 0f) inputRouter.sendScroll(-1)
                                true
                            }
                            else -> false
                        }
                    }
                }
                onViewReady(this)
            }
        },
        update = { view ->
            onViewReady(view)
            if (isPointerLocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !view.hasPointerCapture()) {
                view.requestFocus()
                view.requestPointerCapture()
            }
        },
        modifier = modifier
    )
}

private fun mapMotionButton(actionButton: Int): Int = when (actionButton) {
    MotionEvent.BUTTON_SECONDARY -> 3
    MotionEvent.BUTTON_TERTIARY -> 2
    else -> 1
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun ShadowCastCameraSurface(
    cameraIndex: Int,
    fillScreen: Boolean,
    onCamerasDetected: (count: Int, activeLabel: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }

    previewView.scaleType = if (fillScreen) {
        PreviewView.ScaleType.FILL_CENTER
    } else {
        PreviewView.ScaleType.FIT_CENTER
    }

    DisposableEffect(cameraIndex, lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var disposed = false

        providerFuture.addListener({
            // The provider can arrive after this effect was disposed; binding then would leave the
            // capture card running with no preview on screen.
            if (disposed) return@addListener
            try {
                val cameraProvider = providerFuture.get()
                val ordered = cameraProvider.availableCameraInfos.sortedBy { info ->
                    when (info.lensFacing) {
                        CameraSelector.LENS_FACING_EXTERNAL -> 0
                        CameraSelector.LENS_FACING_BACK -> 1
                        else -> 2
                    }
                }
                if (ordered.isEmpty()) {
                    onCamerasDetected(0, "No USB Capture Found")
                    return@addListener
                }
                val safeIdx = cameraIndex % ordered.size
                val chosenInfo = ordered[safeIdx]
                val label = when (chosenInfo.lensFacing) {
                    CameraSelector.LENS_FACING_EXTERNAL -> "USB ShadowCast #${safeIdx + 1} • 1080p"
                    CameraSelector.LENS_FACING_BACK -> "Rear Camera"
                    CameraSelector.LENS_FACING_FRONT -> "Chromebook Webcam"
                    else -> "Video Input #${safeIdx + 1}"
                }
                onCamerasDetected(ordered.size, label)

                val selector = CameraSelector.Builder()
                    .addCameraFilter { infos -> listOfNotNull(infos.firstOrNull { it == chosenInfo }) }
                    .build()

                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1920, 1080),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val previewBuilder = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)

                // Request highest smooth FPS (prefer 60fps or 30-60fps) if supported by the UVC hardware
                try {
                    val cam2Info = Camera2CameraInfo.from(chosenInfo)
                    val availableRanges = cam2Info.getCameraCharacteristic(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
                    )
                    val bestRange: Range<Int>? = availableRanges?.firstOrNull {
                        it.lower == 60 && it.upper == 60
                    } ?: availableRanges?.filter { it.upper >= 60 }?.maxByOrNull { it.lower }
                    ?: availableRanges?.maxByOrNull { it.upper }

                    if (bestRange != null) {
                        Camera2Interop.Extender(previewBuilder)
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)
                    }
                } catch (_: Exception) {
                }

                val preview = previewBuilder.build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
            } catch (_: Exception) {
                onCamerasDetected(0, "Capture Unavailable")
            }
        }, mainExecutor)

        onDispose {
            disposed = true
            try {
                providerFuture.get().unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

@Composable
private fun StageQuickChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun StageVirtualGamepad(inputRouter: DirectInputRouter) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StagePadIconButton(Icons.Filled.KeyboardArrowUp, "UP") {
                inputRouter.sendVirtualGamepadButton("UP", it)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                StagePadIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "LEFT") {
                    inputRouter.sendVirtualGamepadButton("LEFT", it)
                }
                StagePadIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "RIGHT") {
                    inputRouter.sendVirtualGamepadButton("RIGHT", it)
                }
            }
            StagePadIconButton(Icons.Filled.KeyboardArrowDown, "DOWN") {
                inputRouter.sendVirtualGamepadButton("DOWN", it)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StagePadPill("SELECT") { inputRouter.sendVirtualGamepadButton("SELECT", it) }
            StagePadPill("START") { inputRouter.sendVirtualGamepadButton("START", it) }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StagePadLetter("Y", TelemetryAmber) { inputRouter.sendVirtualGamepadButton("Y", it) }
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                StagePadLetter("X", ElectricCyan) { inputRouter.sendVirtualGamepadButton("X", it) }
                StagePadLetter("B", FaultCoral) { inputRouter.sendVirtualGamepadButton("B", it) }
            }
            StagePadLetter("A", SignalEmerald) { inputRouter.sendVirtualGamepadButton("A", it) }
        }
    }
}

@Composable
private fun StagePadIconButton(icon: ImageVector, label: String, onPressChange: (Boolean) -> Unit) {
    Surface(
        shape = CircleShape,
        color = ObsidianVoid.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.65f)),
        modifier = Modifier
            .size(50.dp)
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        onPressChange(true)
                        tryAwaitRelease()
                        onPressChange(false)
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White)
        }
    }
}

@Composable
private fun StagePadLetter(letter: String, accent: Color, onPressChange: (Boolean) -> Unit) {
    Surface(
        shape = CircleShape,
        color = ObsidianVoid.copy(alpha = 0.75f),
        border = BorderStroke(1.5.dp, accent),
        modifier = Modifier
            .size(50.dp)
            .pointerInput(letter) {
                detectTapGestures(
                    onPress = {
                        onPressChange(true)
                        tryAwaitRelease()
                        onPressChange(false)
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(letter, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun StagePadPill(label: String, onPressChange: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = ObsidianVoid.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .height(48.dp)
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        onPressChange(true)
                        tryAwaitRelease()
                        onPressChange(false)
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}
