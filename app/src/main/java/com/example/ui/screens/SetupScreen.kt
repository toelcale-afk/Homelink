package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.InputTransportMode
import com.example.data.model.StreamPreferences
import com.example.network.HostBridgeScriptProvider
import com.example.network.LinuxHostBundleProvider
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import kotlin.math.roundToInt

@Composable
fun SetupScreen(
    preferences: StreamPreferences,
    onUpdatePreferences: ((StreamPreferences) -> StreamPreferences) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showFullLinuxScript by remember { mutableStateOf(false) }

    // Zero-permission Android Storage Access Framework downloader for homelink-host-linux.sh
    val saveLinuxInstallerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-shellscript")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT.toByteArray(Charsets.UTF_8))
                }
                onNotify("Saved ${LinuxHostBundleProvider.INSTALLER_FILENAME}! Copy it to your Steam Machine and run: bash homelink-host-linux.sh")
            } catch (e: Exception) {
                onNotify("Could not save file: ${e.message}")
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1040.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Linux Host Server & Couch Setup",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Download our own Sunshine-style HomeLink Host for SteamOS/Linux, or set up ShadowCast with Bluetooth & 1-foot Ethernet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Highlighted Download Card: HomeLink Host for Linux (Our Sunshine Server)
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.Terminal, contentDescription = null, tint = ElectricCyan)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "HomeLink Host Steam App (Linux)",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Clickable Steam App • Random PIN Window • TLS 1.3 Video • Encrypted Input",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalEmerald
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Run homelink-host-linux.sh once on your Steam Machine. It automatically adds \"HomeLink Host\" right into Steam's library (shortcuts.vdf) and your desktop menu. Next time, just click HomeLink Host in Steam — a clean window pops up with a fresh random 4-digit PIN and TLS-encrypted streaming.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    saveLinuxInstallerLauncher.launch(LinuxHostBundleProvider.INSTALLER_FILENAME)
                                },
                                modifier = Modifier
                                    .weight(1.3f)
                                    .testTag("download_linux_host_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download Steam App (.sh)")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, LinuxHostBundleProvider.INSTALLER_FILENAME)
                                        putExtra(Intent.EXTRA_TEXT, LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(sendIntent, "Send homelink-host-linux.sh to Steam Machine")
                                    )
                                },
                                modifier = Modifier
                                    .weight(0.9f)
                                    .testTag("share_linux_host_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Share")
                            }
                            OutlinedButton(
                                onClick = {
                                    copyText(
                                        context,
                                        LinuxHostBundleProvider.INSTALLER_FILENAME,
                                        LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT
                                    )
                                    onNotify("Copied full homelink-host-linux.sh installer to clipboard.")
                                },
                                modifier = Modifier.testTag("copy_linux_host_button")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Linux installer", modifier = Modifier.size(16.dp))
                            }
                        }

                        // One-time install command (adds HomeLink Host to Steam & opens the PIN window)
                        CommandBox(
                            command = "${LinuxHostBundleProvider.RUN_INSTALLER_CMD}\n# Optional: also auto-start background service on boot:\n${LinuxHostBundleProvider.INSTALL_SERVICE_CMD}",
                            onCopy = {
                                copyText(context, "Install HomeLink Steam App", LinuxHostBundleProvider.RUN_INSTALLER_CMD)
                                onNotify("Copied one-time Steam App install command.")
                            }
                        )

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = ObsidianVoid,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val preview = remember(showFullLinuxScript) {
                                if (showFullLinuxScript) {
                                    LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT
                                } else {
                                    LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT
                                        .lines()
                                        .take(16)
                                        .joinToString("\n") + "\n# … tap Expand to inspect full Linux installer"
                                }
                            }
                            Text(
                                text = preview,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            )
                        }

                        FilledTonalButton(
                            onClick = { showFullLinuxScript = !showFullLinuxScript },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (showFullLinuxScript) "Collapse Installer Source" else "Inspect Full Linux Installer Source")
                        }
                    }
                }
            }

            item {
                SetupStepCard(
                    stepNumber = "01",
                    title = "ShadowCast + Bluetooth Keyboard & Mouse (Zero Wi-Fi)",
                    description = "Plug your GENKI ShadowCast from Steam Machine HDMI into Chromebook USB-C. Open the Connect tab, tap Activate Bluetooth Keyboard & Mouse, and pair in SteamOS Settings → Bluetooth. Then watch full-screen in the ShadowCast tab.",
                    command = null,
                    onCopy = null
                )
            }

            item {
                SetupStepCard(
                    stepNumber = "02",
                    title = "Direct 1-Foot Ethernet Cable (Gigabit, <1ms, Zero Wi-Fi)",
                    description = "Best for both our Stream tab (H.264) and Direct Cable KVM fallback! Connect an Ethernet cable straight from Steam Machine to a USB-C Ethernet adapter on your Chromebook and run this once on SteamOS so the Steam Machine becomes 10.42.0.1:",
                    command = HostBridgeScriptProvider.DIRECT_ETHERNET_CMD,
                    onCopy = {
                        copyText(context, "Direct Ethernet Command", HostBridgeScriptProvider.DIRECT_ETHERNET_CMD)
                        onNotify("Copied Direct Ethernet shared link command.")
                    }
                )
            }

            item {
                SetupStepCard(
                    stepNumber = "03",
                    title = "Optional: Private SteamOS 5GHz Hotspot & Wake-on-LAN",
                    description = "No Ethernet adapter? Broadcast a private 1-foot Wi-Fi hotspot straight from your Steam Machine (bypassing slow home Wi-Fi), or enable Wake-on-LAN:",
                    command = "${HostBridgeScriptProvider.DIRECT_HOTSPOT_CMD}\n${HostBridgeScriptProvider.WOL_ENABLE_CMD}",
                    onCopy = {
                        copyText(context, "Direct Hotspot Command", HostBridgeScriptProvider.DIRECT_HOTSPOT_CMD)
                        onNotify("Copied SteamOS Direct Hotspot command.")
                    }
                )
            }

            item {
                DisplayAndControllerPreferencesCard(
                    preferences = preferences,
                    onUpdatePreferences = onUpdatePreferences
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun CommandBox(command: String, onCopy: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = ObsidianVoid,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = command,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
            )
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.action_copy_command),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SetupStepCard(
    stepNumber: String,
    title: String,
    description: String,
    command: String?,
    onCopy: (() -> Unit)?
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stepNumber,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (command != null && onCopy != null) {
                CommandBox(command = command, onCopy = onCopy)
            }
        }
    }
}

@Composable
private fun DisplayAndControllerPreferencesCard(
    preferences: StreamPreferences,
    onUpdatePreferences: ((StreamPreferences) -> StreamPreferences) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.section_stream_prefs),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Default Controller Transport",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InputTransportMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.preferredTransport == mode,
                            onClick = { onUpdatePreferences { it.copy(preferredTransport = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Trackpad / Mouse Sensitivity", style = MaterialTheme.typography.titleSmall)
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
                    modifier = Modifier.testTag("setup_sensitivity_slider")
                )
            }

            Column {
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
                    modifier = Modifier.testTag("setup_scroll_slider")
                )
            }

            PreferenceToggleRow(
                title = "Fill Screen on ShadowCast Video",
                subtitle = "Crop edges slightly to fill Chromebook aspect ratio instead of letterboxing",
                checked = preferences.videoFillScreen,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(videoFillScreen = checked) }
                }
            )
            PreferenceToggleRow(
                title = "Show Floating HUD on Launch",
                subtitle = "Display connection badge, pointer lock, and quick keys when video starts",
                checked = preferences.showHudByDefault,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(showHudByDefault = checked) }
                }
            )
            PreferenceToggleRow(
                title = "Show Virtual Gamepad by Default",
                subtitle = "Helpful on touchscreen Chromebooks or Android tablets",
                checked = preferences.showVirtualGamepad,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(showVirtualGamepad = checked) }
                }
            )
            PreferenceToggleRow(
                title = "Keep Chromebook Screen Awake",
                subtitle = "Prevent display sleep while playing or streaming",
                checked = preferences.keepScreenAwake,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(keepScreenAwake = checked) }
                }
            )
        }
    }
}

@Composable
private fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}
