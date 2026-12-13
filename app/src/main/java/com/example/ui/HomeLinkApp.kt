package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.ControllerPinPairingDialog
import com.example.ui.screens.ConnectHubScreen
import com.example.ui.screens.MoonlightStreamScreen
import com.example.ui.screens.PlayStageScreen
import com.example.ui.screens.SetupScreen

private data class NavItemSpec(
    val tab: HomeLinkTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val navItems = listOf(
    NavItemSpec(
        tab = HomeLinkTab.PLAY,
        labelRes = R.string.nav_play,
        selectedIcon = Icons.Filled.LiveTv,
        unselectedIcon = Icons.Outlined.LiveTv,
        testTag = "nav_tab_play"
    ),
    NavItemSpec(
        tab = HomeLinkTab.STREAM,
        labelRes = R.string.nav_stream,
        selectedIcon = Icons.Filled.Cast,
        unselectedIcon = Icons.Outlined.Cast,
        testTag = "nav_tab_stream"
    ),
    NavItemSpec(
        tab = HomeLinkTab.CONNECT,
        labelRes = R.string.nav_connect,
        selectedIcon = Icons.Filled.BluetoothConnected,
        unselectedIcon = Icons.Outlined.Bluetooth,
        testTag = "nav_tab_connect"
    ),
    NavItemSpec(
        tab = HomeLinkTab.SETUP,
        labelRes = R.string.nav_setup,
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download,
        testTag = "nav_tab_setup"
    )
)

@Composable
fun HomeLinkApp(viewModel: HomeLinkViewModel) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val isShadowCastActive by viewModel.isShadowCastActive.collectAsStateWithLifecycle()
    val isFullscreenPlay by viewModel.isFullscreenPlay.collectAsStateWithLifecycle()
    val isPointerLocked by viewModel.isPointerLocked.collectAsStateWithLifecycle()
    val activeTransport by viewModel.activeTransport.collectAsStateWithLifecycle()
    val bluetoothHidState by viewModel.bluetoothHidState.collectAsStateWithLifecycle()
    val cableConnectedEndpoint by viewModel.cableConnectedEndpoint.collectAsStateWithLifecycle()
    val lastTelemetry by viewModel.lastTelemetry.collectAsStateWithLifecycle()
    val networkSnapshot by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val savedHosts by viewModel.savedHosts.collectAsStateWithLifecycle()
    val discoveredLinuxHosts by viewModel.discoveredLinuxHosts.collectAsStateWithLifecycle()
    val isScanningLinuxHosts by viewModel.isScanningLinuxHosts.collectAsStateWithLifecycle()
    val activeLinuxHost by viewModel.activeLinuxHost.collectAsStateWithLifecycle()
    val remoteApps by viewModel.remoteApps.collectAsStateWithLifecycle()
    val activeH264Session by viewModel.activeH264Session.collectAsStateWithLifecycle()
    val h264Telemetry by viewModel.h264Telemetry.collectAsStateWithLifecycle()
    val streamAudioState by viewModel.streamAudioState.collectAsStateWithLifecycle()
    val isStreamAudioMuted by viewModel.isStreamAudioMuted.collectAsStateWithLifecycle()
    val shadowCastStatus by viewModel.shadowCastStatus.collectAsStateWithLifecycle()
    val shadowCastAudioState by viewModel.shadowCastAudioState.collectAsStateWithLifecycle()
    val isShadowCastAudioMuted by viewModel.isShadowCastAudioMuted.collectAsStateWithLifecycle()
    val controllerPinAuthState by viewModel.controllerPinAuthState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showControllerPinDialog by remember { mutableStateOf(false) }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    // Back gesture from secondary tabs returns to ShadowCast Play tab
    BackHandler(enabled = selectedTab != HomeLinkTab.PLAY && !isFullscreenPlay && activeH264Session == null) {
        viewModel.selectTab(HomeLinkTab.PLAY)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail && !isFullscreenPlay) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = selectedTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes), maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isFullscreenPlay) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets(0, 0, 0, 0))
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        navItems.forEach { item ->
                            val selected = selectedTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes), maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (selectedTab) {
                        HomeLinkTab.PLAY -> PlayStageScreen(
                            isShadowCastActive = isShadowCastActive,
                            isFullscreen = isFullscreenPlay,
                            isPointerLocked = isPointerLocked,
                            shadowCastStatus = shadowCastStatus,
                            shadowCastAudioState = shadowCastAudioState,
                            isShadowCastAudioMuted = isShadowCastAudioMuted,
                            controllerPinAuthState = controllerPinAuthState,
                            activeTransport = activeTransport,
                            bluetoothHidState = bluetoothHidState,
                            cableConnectedEndpoint = cableConnectedEndpoint,
                            lastTelemetry = lastTelemetry,
                            preferences = preferences,
                            inputRouter = viewModel.inputRouter,
                            onSetShadowCastActive = viewModel::setShadowCastActive,
                            onStartShadowCastAudio = viewModel::startShadowCastAudio,
                            onToggleShadowCastAudioMute = viewModel::toggleShadowCastAudioMute,
                            onSetFullscreen = viewModel::setFullscreenPlay,
                            onSetPointerLocked = viewModel::setPointerLocked,
                            onToggleVideoFill = {
                                viewModel.updatePreferences { it.copy(videoFillScreen = !it.videoFillScreen) }
                            },
                            onRescanShadowCast = viewModel::rescanShadowCast,
                            onOpenPinPairingDialog = {
                                viewModel.resetPinAuthFailure()
                                showControllerPinDialog = true
                            },
                            onOpenConnect = { viewModel.selectTab(HomeLinkTab.CONNECT) },
                            onOpenSetup = { viewModel.selectTab(HomeLinkTab.SETUP) },
                            onNotify = viewModel::showMessage
                        )

                        HomeLinkTab.STREAM -> MoonlightStreamScreen(
                            discoveredHosts = discoveredLinuxHosts,
                            isScanning = isScanningLinuxHosts,
                            activeHost = activeLinuxHost,
                            remoteApps = remoteApps,
                            activeSession = activeH264Session,
                            telemetry = h264Telemetry,
                            audioState = streamAudioState,
                            isAudioMuted = isStreamAudioMuted,
                            isFullscreen = isFullscreenPlay,
                            isPointerLocked = isPointerLocked,
                            preferences = preferences,
                            inputRouter = viewModel.inputRouter,
                            onScanHosts = viewModel::scanForLinuxHosts,
                            onProbeIp = viewModel::probeLinuxHost,
                            onSelectHost = viewModel::selectLinuxHost,
                            onPairHost = viewModel::pairLinuxHost,
                            onLaunchApp = viewModel::launchAndStreamApp,
                            onAttachSurface = viewModel::attachH264Surface,
                            onDetachSurface = viewModel::detachH264Surface,
                            onStopStream = viewModel::stopH264Stream,
                            onToggleAudioMute = viewModel::toggleStreamAudioMute,
                            onSetFullscreen = viewModel::setFullscreenPlay,
                            onSetPointerLocked = viewModel::setPointerLocked,
                            onOpenLinuxDownload = { viewModel.selectTab(HomeLinkTab.SETUP) },
                            onNotify = viewModel::showMessage
                        )

                        HomeLinkTab.CONNECT -> ConnectHubScreen(
                            activeTransport = activeTransport,
                            bluetoothHidState = bluetoothHidState,
                            controllerPinAuthState = controllerPinAuthState,
                            cableConnectedEndpoint = cableConnectedEndpoint,
                            lastTelemetry = lastTelemetry,
                            networkSnapshot = networkSnapshot,
                            savedHosts = savedHosts,
                            preferences = preferences,
                            inputRouter = viewModel.inputRouter,
                            onSelectTransport = viewModel::setTransportMode,
                            onActivateBluetooth = viewModel::activateBluetoothHid,
                            onConnectBluetoothHost = viewModel::connectBluetoothHost,
                            onDisconnectBluetooth = viewModel::disconnectBluetoothHost,
                            onConnectCable = viewModel::connectDirectCable,
                            onDisconnectCable = viewModel::disconnectDirectCable,
                            onOpenPinPairingDialog = {
                                viewModel.resetPinAuthFailure()
                                showControllerPinDialog = true
                            },
                            onSaveDirectMachine = viewModel::saveDirectMachine,
                            onDeleteSavedHost = viewModel::deleteSavedHost,
                            onWakeHost = viewModel::sendWakeOnLan,
                            onRefreshNetwork = viewModel::refreshEnvironmentInfo,
                            onUpdatePreferences = viewModel::updatePreferences,
                            onGoToPlay = { viewModel.selectTab(HomeLinkTab.PLAY) },
                            onOpenSetup = { viewModel.selectTab(HomeLinkTab.SETUP) },
                            onNotify = viewModel::showMessage
                        )

                        HomeLinkTab.SETUP -> SetupScreen(
                            preferences = preferences,
                            onUpdatePreferences = viewModel::updatePreferences,
                            onNotify = viewModel::showMessage
                        )
                    }
                }
            }
        }

        if (showControllerPinDialog) {
            ControllerPinPairingDialog(
                defaultHostIp = activeLinuxHost?.ipAddress ?: preferences.lastDirectCableIp,
                authState = controllerPinAuthState,
                onAuthenticate = viewModel::authenticateControllerWithPin,
                onDismiss = {
                    viewModel.resetPinAuthFailure()
                    showControllerPinDialog = false
                },
                onNotify = viewModel::showMessage
            )
        }
    }
}
