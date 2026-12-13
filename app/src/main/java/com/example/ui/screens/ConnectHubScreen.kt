package com.example.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import com.example.R
import com.example.data.model.InputTransportMode
import com.example.data.model.SteamHostEntity
import com.example.data.model.StreamPreferences
import com.example.input.BluetoothHidUiState
import com.example.input.DirectInputRouter
import com.example.network.LocalNetworkSnapshot
import com.example.ui.components.ControllerPinAuthState
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FaultCoral
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryAmber
import kotlin.math.roundToInt

@Composable
fun ConnectHubScreen(
    activeTransport: InputTransportMode,
    bluetoothHidState: BluetoothHidUiState,
    controllerPinAuthState: ControllerPinAuthState,
    cableConnectedEndpoint: String?,
    lastTelemetry: String,
    networkSnapshot: LocalNetworkSnapshot,
    savedHosts: List<SteamHostEntity>,
    preferences: StreamPreferences,
    inputRouter: DirectInputRouter,
    onSelectTransport: (InputTransportMode) -> Unit,
    onActivateBluetooth: () -> Unit,
    onConnectBluetoothHost: (String) -> Unit,
    onDisconnectBluetooth: () -> Unit,
    onConnectCable: (ip: String, port: Int) -> Unit,
    onDisconnectCable: () -> Unit,
    onOpenPinPairingDialog: () -> Unit,
    onSaveDirectMachine: (name: String, ip: String, port: Int, mac: String) -> Unit,
    onDeleteSavedHost: (SteamHostEntity) -> Unit,
    onWakeHost: (SteamHostEntity) -> Unit,
    onRefreshNetwork: () -> Unit,
    onUpdatePreferences: ((StreamPreferences) -> StreamPreferences) -> Unit,
    onGoToPlay: () -> Unit,
    onOpenSetup: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var machineName by remember { mutableStateOf("Couch Steam Machine") }
    var cableIp by remember(preferences.lastDirectCableIp) { mutableStateOf(preferences.lastDirectCableIp) }
    var cablePort by remember(preferences.lastDirectCablePort) { mutableStateOf(preferences.lastDirectCablePort.toString()) }
    var macAddress by remember { mutableStateOf("") }

    val focusRequester = remember { FocusRequester() }

    val requiredBtPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            emptyArray()
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            onActivateBluetooth()
        } else {
            onNotify("Bluetooth permission is needed to pair as a keyboard and mouse.")
        }
    }

    fun requestOrActivateBluetooth() {
        val granted = requiredBtPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            onActivateBluetooth()
        } else {
            btPermissionLauncher.launch(requiredBtPermissions)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWide = maxWidth >= 720.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1080.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = if (isWide) 24.dp else 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.connect_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.connect_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onGoToPlay,
                        modifier = Modifier.testTag("connect_go_to_play_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open Play")
                    }
                }
            }

            // Secure Steam Machine 4-Digit PIN Authentication Card
            item {
                val authenticated = controllerPinAuthState as? ControllerPinAuthState.Authenticated
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.2.dp,
                        if (authenticated != null) SignalEmerald.copy(alpha = 0.75f) else ElectricCyan.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (authenticated != null) Icons.Filled.VerifiedUser else Icons.Filled.Security,
                                contentDescription = null,
                                tint = if (authenticated != null) SignalEmerald else ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (authenticated != null) {
                                        "Authenticated: ${authenticated.hostLabel}"
                                    } else {
                                        "Secure 4-Digit Steam Machine PIN Pairing"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (authenticated != null) SignalEmerald else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (authenticated != null) {
                                        "${authenticated.ipAddress} • TLS Pinned (${authenticated.certFingerprintShort}) • Encrypted UDP"
                                    } else {
                                        "Generate a random 4-digit code or enter your Steam App PIN to encrypt keyboard & trackpad input."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onOpenPinPairingDialog,
                            modifier = Modifier.testTag("open_controller_pin_dialog_button")
                        ) {
                            Icon(Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (authenticated != null) "Manage PIN" else "PIN Pair")
                        }
                    }
                }
            }

            // Transport Selector Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = activeTransport == InputTransportMode.BLUETOOTH_HID,
                        onClick = { onSelectTransport(InputTransportMode.BLUETOOTH_HID) },
                        leadingIcon = {
                            Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Bluetooth HID (Recommended)") },
                        modifier = Modifier.testTag("select_bt_transport_chip")
                    )
                    FilterChip(
                        selected = activeTransport == InputTransportMode.DIRECT_CABLE_UDP,
                        onClick = { onSelectTransport(InputTransportMode.DIRECT_CABLE_UDP) },
                        leadingIcon = {
                            Icon(Icons.Filled.Cable, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Direct 1-Foot Cable Fallback") },
                        modifier = Modifier.testTag("select_cable_transport_chip")
                    )
                }
            }

            // Primary / Fallback Connection Cards
            item {
                if (activeTransport == InputTransportMode.BLUETOOTH_HID) {
                    BluetoothPairingCard(
                        state = bluetoothHidState,
                        onActivate = { requestOrActivateBluetooth() },
                        onMakeDiscoverable = {
                            try {
                                val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                onNotify("Open Chromebook Bluetooth settings to pair your Steam Machine.")
                            }
                        },
                        onConnectHost = onConnectBluetoothHost,
                        onDisconnect = onDisconnectBluetooth,
                        onSwitchToCable = { onSelectTransport(InputTransportMode.DIRECT_CABLE_UDP) }
                    )
                } else {
                    DirectCableFallbackCard(
                        machineName = machineName,
                        cableIp = cableIp,
                        cablePort = cablePort,
                        macAddress = macAddress,
                        connectedEndpoint = cableConnectedEndpoint,
                        networkSnapshot = networkSnapshot,
                        savedHosts = savedHosts,
                        onMachineNameChange = { machineName = it },
                        onIpChange = { cableIp = it },
                        onPortChange = { cablePort = it.filter(Char::isDigit) },
                        onMacChange = { macAddress = it },
                        onConnect = {
                            val parsedPort = cablePort.toIntOrNull() ?: 8766
                            onConnectCable(cableIp, parsedPort)
                        },
                        onDisconnect = onDisconnectCable,
                        onSaveMachine = {
                            val parsedPort = cablePort.toIntOrNull() ?: 8766
                            onSaveDirectMachine(machineName, cableIp, parsedPort, macAddress)
                        },
                        onDeleteHost = onDeleteSavedHost,
                        onWakeHost = onWakeHost,
                        onRefreshNetwork = onRefreshNetwork,
                        onOpenSetup = onOpenSetup
                    )
                }
            }

            // Live Keyboard & Trackpad Test Pad + Sensitivity Controls
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Live Keyboard & Trackpad Test Pad",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = ObsidianVoid
                            ) {
                                Text(
                                    text = lastTelemetry,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(164.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(ObsidianVoid)
                                .focusRequester(focusRequester)
                                .focusable()
                                .onPreviewKeyEvent { keyEvent ->
                                    val pressed = keyEvent.type == KeyEventType.KeyDown
                                    val released = keyEvent.type == KeyEventType.KeyUp
                                    if (pressed || released) {
                                        inputRouter.sendKey(keyEvent.key.nativeKeyCode, pressed)
                                    } else {
                                        false
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = {
                                            focusRequester.requestFocus()
                                            inputRouter.sendMouseClick(1)
                                        }
                                    )
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        inputRouter.sendRelativeMouse(dragAmount.x, dragAmount.y)
                                    }
                                }
                                .testTag("connect_input_test_pad"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Filled.Keyboard, contentDescription = null, tint = ElectricCyan)
                                    Icon(Icons.Filled.TouchApp, contentDescription = null, tint = SignalEmerald)
                                }
                                Text(
                                    text = "Click here, type any keys, or drag to test your Steam Machine cursor",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { inputRouter.sendMouseClick(1) },
                                modifier = Modifier.weight(1f).testTag("test_left_click_button")
                            ) {
                                Icon(Icons.Filled.Mouse, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Left Click")
                            }
                            FilledTonalButton(
                                onClick = { inputRouter.sendMouseClick(3) },
                                modifier = Modifier.weight(1f).testTag("test_right_click_button")
                            ) {
                                Text("Right Click")
                            }
                            OutlinedButton(onClick = { inputRouter.sendScroll(1) }) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Scroll up")
                            }
                            OutlinedButton(onClick = { inputRouter.sendScroll(-1) }) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Scroll down")
                            }
                        }

                        // Sensitivity & Scroll Speed Sliders
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Mouse / Trackpad Sensitivity", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${"%.1f".format(preferences.mouseSensitivity)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricCyan
                                )
                            }
                            Slider(
                                value = preferences.mouseSensitivity,
                                onValueChange = { v -> onUpdatePreferences { it.copy(mouseSensitivity = v) } },
                                valueRange = 0.5f..3.5f,
                                modifier = Modifier.testTag("mouse_sensitivity_slider")
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Scroll Wheel Speed", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${preferences.scrollSpeed}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricCyan
                                )
                            }
                            Slider(
                                value = preferences.scrollSpeed.toFloat(),
                                onValueChange = { v -> onUpdatePreferences { it.copy(scrollSpeed = v.roundToInt()) } },
                                valueRange = 1f..8f,
                                steps = 6,
                                modifier = Modifier.testTag("scroll_speed_slider")
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun BluetoothPairingCard(
    state: BluetoothHidUiState,
    onActivate: () -> Unit,
    onMakeDiscoverable: () -> Unit,
    onConnectHost: (String) -> Unit,
    onDisconnect: () -> Unit,
    onSwitchToCable: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (state is BluetoothHidUiState.Connected) SignalEmerald else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state) {
                is BluetoothHidUiState.Idle -> {
                    Text(
                        text = "Pair Chromebook as a Hardware Keyboard & Mouse",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Zero Wi-Fi and zero host apps needed. Activate Bluetooth HID here, then select your Chromebook in Steam Machine Settings → Bluetooth.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onActivate,
                        modifier = Modifier.testTag("activate_bt_hid_button")
                    ) {
                        Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_activate_bt))
                    }
                }

                is BluetoothHidUiState.Registering -> {
                    Text(
                        text = "Activating Bluetooth HID Keyboard & Mouse profile…",
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryAmber
                    )
                }

                is BluetoothHidUiState.Ready -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bluetooth HID Active — Pick Your Steam Machine",
                                style = MaterialTheme.typography.titleMedium,
                                color = SignalEmerald
                            )
                            Text(
                                text = "Tap a paired device below, or make this Chromebook discoverable to pair from SteamOS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onMakeDiscoverable,
                            modifier = Modifier.testTag("bt_discoverable_button")
                        ) {
                            Text(stringResource(R.string.action_make_discoverable))
                        }
                    }

                    if (state.pairedDevices.isEmpty()) {
                        Text(
                            text = "No paired Bluetooth devices yet. Tap Make Discoverable and pair from your Steam Machine's Bluetooth menu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TelemetryAmber
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.pairedDevices.forEach { device ->
                                FilledTonalButton(onClick = { onConnectHost(device.address) }) {
                                    Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(device.name)
                                }
                            }
                        }
                    }
                }

                is BluetoothHidUiState.Connecting -> {
                    Text(
                        text = "Connecting Bluetooth Keyboard & Mouse to ${state.targetName}…",
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryAmber
                    )
                }

                is BluetoothHidUiState.Connected -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(SignalEmerald)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Filled.BluetoothConnected, contentDescription = null, tint = SignalEmerald)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Connected to ${state.hostName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SignalEmerald
                                )
                                Text(
                                    text = "Switch to the Play tab to view ShadowCast and play with your Chromebook keyboard & trackpad.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = FaultCoral)
                        ) {
                            Text(stringResource(R.string.action_disconnect))
                        }
                    }
                }

                is BluetoothHidUiState.Unsupported -> {
                    Text(
                        text = "Bluetooth HID Unavailable on This Device",
                        style = MaterialTheme.typography.titleMedium,
                        color = TelemetryAmber
                    )
                    Text(
                        text = state.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onSwitchToCable,
                        modifier = Modifier.testTag("bt_fallback_to_cable_button")
                    ) {
                        Icon(Icons.Filled.Cable, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Switch to Direct 1-Foot Cable Fallback")
                    }
                }

                is BluetoothHidUiState.Error -> {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium, color = FaultCoral)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onActivate) { Text("Retry") }
                        OutlinedButton(onClick = onSwitchToCable) { Text("Use Direct Cable") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectCableFallbackCard(
    machineName: String,
    cableIp: String,
    cablePort: String,
    macAddress: String,
    connectedEndpoint: String?,
    networkSnapshot: LocalNetworkSnapshot,
    savedHosts: List<SteamHostEntity>,
    onMachineNameChange: (String) -> Unit,
    onIpChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onMacChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSaveMachine: () -> Unit,
    onDeleteHost: (SteamHostEntity) -> Unit,
    onWakeHost: (SteamHostEntity) -> Unit,
    onRefreshNetwork: () -> Unit,
    onOpenSetup: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (connectedEndpoint != null) SignalEmerald else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.SettingsEthernet,
                        contentDescription = null,
                        tint = if (networkSnapshot.isDirectCable) SignalEmerald else ElectricCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Direct 1-Foot Cable Fallback",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = networkSnapshot.localIp?.let {
                                "${networkSnapshot.transportLabel} • Chromebook IP: $it"
                            } ?: networkSnapshot.transportLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (networkSnapshot.isDirectCable) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onRefreshNetwork) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Refresh")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cableIp,
                    onValueChange = onIpChange,
                    label = { Text("Steam Machine IP") },
                    placeholder = { Text("10.42.0.1") },
                    singleLine = true,
                    modifier = Modifier.weight(2f).testTag("cable_ip_input")
                )
                OutlinedTextField(
                    value = cablePort,
                    onValueChange = onPortChange,
                    label = { Text("UDP Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("cable_port_input")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = machineName,
                    onValueChange = onMachineNameChange,
                    label = { Text("Label (Optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = macAddress,
                    onValueChange = onMacChange,
                    label = { Text("MAC for WoL (Optional)") },
                    placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (connectedEndpoint != null) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = FaultCoral),
                        modifier = Modifier.testTag("cable_disconnect_button")
                    ) {
                        Text(stringResource(R.string.action_unlink_cable))
                    }
                } else {
                    Button(
                        onClick = onConnect,
                        modifier = Modifier.testTag("cable_connect_button")
                    ) {
                        Icon(Icons.Filled.Cable, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_link_cable))
                    }
                }

                FilledTonalButton(
                    onClick = onSaveMachine,
                    modifier = Modifier.testTag("save_cable_machine_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save_machine))
                }

                OutlinedButton(onClick = onOpenSetup) {
                    Text("Cable Script")
                }
            }

            if (savedHosts.isNotEmpty()) {
                Text(
                    text = "Saved Steam Machines",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                savedHosts.forEach { host ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(host.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${host.ipAddress}:${host.inputPort}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    onIpChange(host.ipAddress)
                                    onPortChange(host.inputPort.toString())
                                    onConnect()
                                }) {
                                    Text("Link")
                                }
                                if (host.macAddress.isNotBlank()) {
                                    IconButton(onClick = { onWakeHost(host) }) {
                                        Icon(
                                            Icons.Filled.PowerSettingsNew,
                                            contentDescription = stringResource(R.string.action_wake),
                                            tint = SignalEmerald
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteHost(host) }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Delete saved host",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
