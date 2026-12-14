package com.example.ui.screens

import android.app.Activity
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.StreamPreferences
import com.example.input.DirectInputRouter
import com.example.network.AudioStreamState
import com.example.network.H264StreamTelemetry
import com.example.network.LinuxHostStatus
import com.example.network.RemoteAppEntry
import com.example.ui.H264SessionConfig
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FaultCoral
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryAmber
import kotlin.math.roundToInt

@Composable
fun MoonlightStreamScreen(
    discoveredHosts: List<LinuxHostStatus>,
    isScanning: Boolean,
    activeHost: LinuxHostStatus?,
    remoteApps: List<RemoteAppEntry>,
    activeSession: H264SessionConfig?,
    telemetry: H264StreamTelemetry?,
    audioState: AudioStreamState,
    isAudioMuted: Boolean,
    isFullscreen: Boolean,
    isPointerLocked: Boolean,
    preferences: StreamPreferences,
    inputRouter: DirectInputRouter,
    onScanHosts: () -> Unit,
    onProbeIp: (String) -> Unit,
    onSelectHost: (LinuxHostStatus) -> Unit,
    onPairHost: (LinuxHostStatus, String) -> Unit,
    onLaunchApp: (host: LinuxHostStatus, app: RemoteAppEntry, w: Int, h: Int, fps: Int, mbps: Int) -> Unit,
    onAttachSurface: (Surface) -> Unit,
    onDetachSurface: () -> Unit,
    onStopStream: () -> Unit,
    onToggleAudioMute: () -> Unit,
    onSetFullscreen: (Boolean) -> Unit,
    onSetPointerLocked: (Boolean) -> Unit,
    onOpenLinuxDownload: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (activeSession != null) {
        HardwareH264PlayerStage(
            session = activeSession,
            telemetry = telemetry,
            audioState = audioState,
            isAudioMuted = isAudioMuted,
            isFullscreen = isFullscreen,
            isPointerLocked = isPointerLocked,
            keepScreenAwake = preferences.keepScreenAwake,
            inputRouter = inputRouter,
            onAttachSurface = onAttachSurface,
            onDetachSurface = onDetachSurface,
            onStopStream = onStopStream,
            onToggleAudioMute = onToggleAudioMute,
            onSetFullscreen = onSetFullscreen,
            onSetPointerLocked = onSetPointerLocked,
            onNotify = onNotify,
            modifier = modifier
        )
        return
    }

    var manualIp by remember(preferences.lastDirectCableIp) { mutableStateOf(preferences.lastDirectCableIp) }
    var selectedFps by remember { mutableIntStateOf(60) }
    var bitrateMbps by remember { mutableIntStateOf(20) } // 20 Mbps 1080p60 is steadier on Wi-Fi than 25
    var pairingTarget by remember { mutableStateOf<LinuxHostStatus?>(null) }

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
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "HomeLink Stream (Our Moonlight + Sunshine)",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Click HomeLink Host inside Steam on your Steam Machine, enter its random 4-digit PIN, and stream encrypted H.264 video directly.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "1080p60 • TLS + Audio",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalEmerald,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onScanHosts,
                                enabled = !isScanning,
                                modifier = Modifier.testTag("scan_linux_hosts_button")
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Scanning…")
                                } else {
                                    Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Find Linux Hosts")
                                }
                            }

                            FilledTonalButton(
                                onClick = onOpenLinuxDownload,
                                modifier = Modifier.testTag("stream_download_linux_host_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download Linux Host")
                            }
                        }
                    }
                }
            }

            // Direct IP Connect Bar (defaults to 10.42.0.1 for 1-foot Direct Ethernet)
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("Steam Machine IP (10.42.0.1 for Direct Cable)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("linux_host_ip_input")
                        )
                        Button(
                            onClick = { onProbeIp(manualIp) },
                            modifier = Modifier.testTag("probe_linux_host_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Connect")
                        }
                    }
                }
            }

            // Discovered Linux Host Cards
            if (discoveredHosts.isNotEmpty()) {
                item {
                    Text(
                        text = "Discovered HomeLink Linux Hosts",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(discoveredHosts, key = { it.ipAddress }) { host ->
                    LinuxHostCard(
                        host = host,
                        isSelected = activeHost?.ipAddress == host.ipAddress,
                        onSelect = { onSelectHost(host) },
                        onPair = { pairingTarget = host }
                    )
                }
            }

            // Active Connected Host App Grid + Quality Presets
            if (activeHost != null) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Computer, contentDescription = null, tint = SignalEmerald)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = activeHost.hostname,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${activeHost.ipAddress} • ${if (activeHost.isTlsEnabled) "TLS Encrypted" else "Direct"} • ${activeHost.encoder} • ${activeHost.latencyMs}ms",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ElectricCyan
                                        )
                                    }
                                }
                                if (activeHost.isPaired) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Icon(Icons.Filled.Verified, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (activeHost.isTlsEnabled) "Paired • TLS" else "Paired",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SignalEmerald
                                            )
                                        }
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = { pairingTarget = activeHost },
                                        modifier = Modifier.testTag("pair_active_host_button")
                                    ) {
                                        Icon(Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Pair PIN")
                                    }
                                }
                            }

                            // 1080p Graphics & Framing Presets (locked to crisp 1920x1080)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "1080p Full HD",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ElectricCyan,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("stream_1080p_badge")
                                    )
                                }
                                listOf(60, 30).forEach { fps ->
                                    FilterChip(
                                        selected = selectedFps == fps,
                                        onClick = { selectedFps = fps },
                                        label = { Text("${fps}fps") },
                                        modifier = Modifier.testTag("stream_fps_${fps}_chip")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(
                                    15 to "Balanced 15M",
                                    25 to "Crisp 25M",
                                    35 to "Max 35M"
                                ).forEach { (presetMbps, label) ->
                                    FilterChip(
                                        selected = bitrateMbps == presetMbps,
                                        onClick = { bitrateMbps = presetMbps },
                                        label = { Text(label) }
                                    )
                                }
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("1080p High-Profile H.264 + Stereo Audio", style = MaterialTheme.typography.titleSmall)
                                    Text("$bitrateMbps Mbps", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                                }
                                Slider(
                                    value = bitrateMbps.toFloat(),
                                    onValueChange = { bitrateMbps = it.roundToInt() },
                                    valueRange = 10f..40f
                                )
                            }

                            Text(
                                text = "Launch & Stream (1080p + Sound)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            val streamW = 1920
                            val streamH = 1080
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                remoteApps.filterNot { it.id.startsWith("game_") }.forEach { app ->
                                    Card(
                                        onClick = {
                                            if (!activeHost.isPaired) {
                                                pairingTarget = activeHost
                                            } else {
                                                onLaunchApp(activeHost, app, streamW, streamH, selectedFps, bitrateMbps)
                                            }
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("launch_app_${app.id}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (app.id.contains("steam")) Icons.Filled.SportsEsports else Icons.Filled.Computer,
                                                contentDescription = null,
                                                tint = ElectricCyan
                                            )
                                            Text(
                                                text = app.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Tap to Stream",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SignalEmerald
                                            )
                                        }
                                    }
                                }
                            }

                            val steamGames = remoteApps.filter { it.id.startsWith("game_") }
                            if (steamGames.isNotEmpty()) {
                                Text(
                                    text = "Your Steam Games",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    steamGames.forEach { game ->
                                        Card(
                                            onClick = {
                                                if (!activeHost.isPaired) {
                                                    pairingTarget = activeHost
                                                } else {
                                                    onLaunchApp(activeHost, game, streamW, streamH, selectedFps, bitrateMbps)
                                                }
                                            },
                                            shape = MaterialTheme.shapes.medium,
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("launch_app_${game.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.SportsEsports,
                                                    contentDescription = null,
                                                    tint = ElectricCyan
                                                )
                                                Text(
                                                    text = game.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "Play",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = SignalEmerald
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

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    pairingTarget?.let { target ->
        PinPairingDialog(
            host = target,
            onDismiss = { pairingTarget = null },
            onSubmitPin = { pin ->
                onPairHost(target, pin)
                pairingTarget = null
            }
        )
    }
}

@Composable
private fun LinuxHostCard(
    host: LinuxHostStatus,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onPair: () -> Unit
) {
    Card(
        onClick = onSelect,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (isSelected) ElectricCyan else MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(host.hostname, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${host.ipAddress} • ${host.encoder} • ${host.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!host.isPaired) {
                    OutlinedButton(onClick = onPair) { Text("Pair PIN") }
                }
                Button(onClick = onSelect) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Open")
                }
            }
        }
    }
}

@Composable
private fun PinPairingDialog(
    host: LinuxHostStatus,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Pair with ${host.hostname}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the random 4-digit PIN displayed inside the HomeLink Host Steam App on ${host.hostname}. Pairing pins this host's TLS certificate and encrypts both video and keyboard/mouse input:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4) pin = it.filter(Char::isDigit) },
                    label = { Text("4-Digit Steam App PIN") },
                    placeholder = { Text("e.g. 7419") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("pair_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitPin(pin) },
                enabled = pin.length == 4,
                modifier = Modifier.testTag("confirm_pair_pin_button")
            ) {
                Text("Pair")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun HardwareH264PlayerStage(
    session: H264SessionConfig,
    telemetry: H264StreamTelemetry?,
    audioState: AudioStreamState,
    isAudioMuted: Boolean,
    isFullscreen: Boolean,
    isPointerLocked: Boolean,
    keepScreenAwake: Boolean,
    inputRouter: DirectInputRouter,
    onAttachSurface: (Surface) -> Unit,
    onDetachSurface: () -> Unit,
    onStopStream: () -> Unit,
    onToggleAudioMute: () -> Unit,
    onSetFullscreen: (Boolean) -> Unit,
    onSetPointerLocked: (Boolean) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pointerHostView by remember { mutableStateOf<View?>(null) }
    var lastEscTapMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(keepScreenAwake) {
        val window = (context as? Activity)?.window
        if (keepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler {
        if (isPointerLocked) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                pointerHostView?.releasePointerCapture()
            }
            onSetPointerLocked(false)
        } else if (isFullscreen) {
            onSetFullscreen(false)
        } else {
            onStopStream()
        }
    }

    fun togglePointerLock() {
        val v = pointerHostView ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (isPointerLocked) {
                v.releasePointerCapture()
                onSetPointerLocked(false)
            } else {
                v.requestFocus()
                v.requestPointerCapture()
                onSetPointerLocked(true)
                onNotify("Mouse & keyboard locked to ${session.host.hostname}. Press Esc twice to unlock.")
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Hardware MediaCodec 1080p SurfaceView (crisp 16:9 native framebuffer sizing)
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.setFixedSize(session.width, session.height)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            holder.setFixedSize(session.width, session.height)
                            onAttachSurface(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            onDetachSurface()
                        }
                    })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        )

        // ChromeOS Pointer Capture & Keyboard Overlay
        AndroidView(
            factory = { ctx ->
                object : View(ctx) {
                    override fun onPointerCaptureChange(hasCapture: Boolean) {
                        super.onPointerCaptureChange(hasCapture)
                        onSetPointerLocked(hasCapture)
                    }
                }.apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setOnKeyListener { v, keyCode, event ->
                        val pressed = event.action == KeyEvent.ACTION_DOWN
                        val released = event.action == KeyEvent.ACTION_UP
                        if (!pressed && !released) return@setOnKeyListener false
                        if (pressed && keyCode == KeyEvent.KEYCODE_ESCAPE && event.repeatCount == 0) {
                            val now = System.currentTimeMillis()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasPointerCapture() &&
                                now - lastEscTapMs <= 450L
                            ) {
                                v.releasePointerCapture()
                                onSetPointerLocked(false)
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
                                    val btn = if (event.actionButton == MotionEvent.BUTTON_SECONDARY) 3 else 1
                                    inputRouter.sendMouseButton(btn, true)
                                    true
                                }
                                MotionEvent.ACTION_BUTTON_RELEASE -> {
                                    val btn = if (event.actionButton == MotionEvent.BUTTON_SECONDARY) 3 else 1
                                    inputRouter.sendMouseButton(btn, false)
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
                    pointerHostView = this
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isPointerLocked) {
                    if (!isPointerLocked) {
                        detectTapGestures(
                            onTap = {
                                pointerHostView?.requestFocus()
                                inputRouter.sendMouseClick(1)
                            },
                            onDoubleTap = { togglePointerLock() }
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
        )

        // Top Stream Telemetry HUD
        Surface(
            color = ObsidianVoid.copy(alpha = 0.85f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when (telemetry) {
                                is H264StreamTelemetry.Live -> SignalEmerald
                                is H264StreamTelemetry.Error -> FaultCoral
                                else -> TelemetryAmber
                            }
                        )
                )
                Text("${session.host.hostname} • ${session.appName}", style = MaterialTheme.typography.titleSmall)
                when (telemetry) {
                    is H264StreamTelemetry.Live -> {
                        Text(
                            text = if (telemetry.isEncrypted) "TLS • 1080p" else "1080p H.264",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (telemetry.isEncrypted) SignalEmerald else ElectricCyan
                        )
                        Text("${telemetry.fps} FPS", style = MaterialTheme.typography.labelMedium, color = SignalEmerald)
                        Text("${"%.1f".format(telemetry.bitrateMbps)} Mbps", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                        if (telemetry.isUdp) {
                            Text(
                                "UDP • ${"%.1f".format(telemetry.lossPercent)}% loss",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (telemetry.lossPercent > 2.0) FaultCoral else SignalEmerald
                            )
                        }
                        if (telemetry.decodeLatencyMs > 0) {
                            Text("${telemetry.decodeLatencyMs} ms decode", style = MaterialTheme.typography.labelMedium, color = TelemetryAmber)
                        }
                    }
                    is H264StreamTelemetry.Connecting, null -> {
                        Text("Establishing TLS 1080p…", style = MaterialTheme.typography.labelSmall, color = TelemetryAmber)
                    }
                    is H264StreamTelemetry.Error -> {
                        Text(telemetry.message, style = MaterialTheme.typography.labelSmall, color = FaultCoral)
                    }
                }
                if (audioState is AudioStreamState.Live) {
                    Text("• Sound ON", style = MaterialTheme.typography.labelSmall, color = SignalEmerald)
                } else if (audioState is AudioStreamState.Muted) {
                    Text("• Muted", style = MaterialTheme.typography.labelSmall, color = TelemetryAmber)
                }
            }
        }

        // Top-right player controls
        Surface(
            color = ObsidianVoid.copy(alpha = 0.85f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleAudioMute,
                    modifier = Modifier.testTag("stream_audio_mute_button")
                ) {
                    Icon(
                        imageVector = if (isAudioMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isAudioMuted) "Unmute game audio" else "Mute game audio",
                        tint = if (isAudioMuted) TelemetryAmber else SignalEmerald
                    )
                }
                IconButton(onClick = { togglePointerLock() }) {
                    Icon(
                        imageVector = if (isPointerLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = "Lock pointer",
                        tint = if (isPointerLocked) SignalEmerald else ElectricCyan
                    )
                }
                IconButton(onClick = { onSetFullscreen(!isFullscreen) }) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        contentDescription = "Fullscreen"
                    )
                }
                IconButton(onClick = onStopStream) {
                    Icon(Icons.Filled.Close, contentDescription = "Stop stream", tint = FaultCoral)
                }
            }
        }
    }
}
