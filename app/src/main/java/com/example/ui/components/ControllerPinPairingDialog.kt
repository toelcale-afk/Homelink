package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.network.HomeLinkCrypto
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FaultCoral
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryAmber
import kotlinx.coroutines.delay

enum class PinPairingDirection {
    GENERATE_RANDOM_CODE,
    ENTER_STEAM_HOST_CODE
}

sealed class ControllerPinAuthState {
    data object Idle : ControllerPinAuthState()
    data object Authenticating : ControllerPinAuthState()
    data class Authenticated(
        val hostLabel: String,
        val ipAddress: String,
        val isTlsEncrypted: Boolean,
        val certFingerprintShort: String
    ) : ControllerPinAuthState()
    data class Failed(val message: String) : ControllerPinAuthState()
}

/**
 * Secure Steam Machine 4-digit PIN Pairing Dialog for authenticating the Chromebook controller.
 * Supports:
 * 1) Generating a cryptographically random 4-digit PIN (SecureRandom) with 120s auto-expiry &
 *    1-tap regenerate to lock down the Steam Machine host command (`homelink-host --pin XXXX`),
 * 2) Entering the random 4-digit PIN displayed in the clickable HomeLink Host Steam App.
 *
 * Authenticating performs a real TLS handshake, pins the host's SHA-256 certificate, and activates
 * encrypted + HMAC-authenticated UDP controller packets (HL1E).
 */
@Composable
fun ControllerPinPairingDialog(
    defaultHostIp: String,
    authState: ControllerPinAuthState,
    onAuthenticate: (hostIp: String, pin: String) -> Unit,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(PinPairingDirection.GENERATE_RANDOM_CODE) }
    var hostIp by remember(defaultHostIp) { mutableStateOf(defaultHostIp.ifBlank { "10.42.0.1" }) }
    var generatedPin by remember { mutableStateOf(HomeLinkCrypto.generateSecureFourDigitPin()) }
    var enteredPin by remember { mutableStateOf("") }
    var secondsLeft by remember { mutableIntStateOf(120) }

    // Countdown timer for generated random 4-digit PIN; auto-rotates on expiry for security
    LaunchedEffect(generatedPin, mode) {
        if (mode != PinPairingDirection.GENERATE_RANDOM_CODE) return@LaunchedEffect
        secondsLeft = 120
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        }
        generatedPin = HomeLinkCrypto.generateSecureFourDigitPin()
    }

    val activePin = if (mode == PinPairingDirection.GENERATE_RANDOM_CODE) generatedPin else enteredPin
    val isAuthenticating = authState is ControllerPinAuthState.Authenticating
    val canSubmit = !isAuthenticating && hostIp.trim().isNotBlank() && activePin.length == 4

    AlertDialog(
        onDismissRequest = { if (!isAuthenticating) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = null,
                    tint = ElectricCyan
                )
                Text(
                    text = "Secure Steam Machine PIN Pairing",
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Mode toggle: Generate random 4-digit PIN vs Enter Steam App's 4-digit PIN
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = mode == PinPairingDirection.GENERATE_RANDOM_CODE,
                        onClick = { mode = PinPairingDirection.GENERATE_RANDOM_CODE },
                        label = { Text("Random PIN") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_mode_generate_chip")
                    )
                    FilterChip(
                        selected = mode == PinPairingDirection.ENTER_STEAM_HOST_CODE,
                        onClick = { mode = PinPairingDirection.ENTER_STEAM_HOST_CODE },
                        label = { Text("Enter Host PIN") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_mode_enter_chip")
                    )
                }

                OutlinedTextField(
                    value = hostIp,
                    onValueChange = { hostIp = it },
                    label = { Text("Steam Machine IP (Direct Cable: 10.42.0.1)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_dialog_host_ip_input")
                )

                if (mode == PinPairingDirection.GENERATE_RANDOM_CODE) {
                    Text(
                        text = "Generated one-time 4-digit security code (expires in ${secondsLeft}s). Start your Steam Machine host with this PIN, then tap Authenticate:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 4-Digit Random PIN Display Boxes
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generated_pin_display"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                    ) {
                        generatedPin.forEach { digit ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianVoid,
                                border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.75f)),
                                modifier = Modifier.size(width = 56.dp, height = 64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = digit.toString(),
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 30.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = ElectricCyan,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                generatedPin = HomeLinkCrypto.generateSecureFourDigitPin()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("regenerate_pin_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New Code")
                        }

                        val pinCmd = "homelink-host --pin $generatedPin"
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("HomeLink PIN Command", pinCmd))
                                onNotify("Copied: $pinCmd")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_pin_command_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Cmd")
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ObsidianVoid,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "homelink-host --pin $generatedPin",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = SignalEmerald,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("HomeLink PIN", generatedPin))
                                    onNotify("Copied 4-digit PIN $generatedPin")
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ContentCopy,
                                    contentDescription = "Copy 4-digit PIN",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Enter the random 4-digit code displayed inside the HomeLink Host Steam App on your Steam Machine:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = enteredPin,
                        onValueChange = { if (it.length <= 4) enteredPin = it.filter(Char::isDigit) },
                        label = { Text("4-Digit Steam Machine PIN") },
                        placeholder = { Text("e.g. 7419") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("enter_host_pin_input")
                    )
                }

                // Live authentication feedback banner
                when (authState) {
                    is ControllerPinAuthState.Authenticated -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SignalEmerald.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(18.dp))
                                Column {
                                    Text(
                                        text = "Authenticated with ${authState.hostLabel}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SignalEmerald
                                    )
                                    Text(
                                        text = if (authState.isTlsEncrypted) {
                                            "TLS Pinned (${authState.certFingerprintShort}) • Encrypted UDP Active"
                                        } else {
                                            "Encrypted UDP Controller Active"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    is ControllerPinAuthState.Failed -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = FaultCoral.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, FaultCoral.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = authState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = FaultCoral,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    is ControllerPinAuthState.Authenticating -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ElectricCyan)
                            Text(
                                text = "Verifying PIN & pinning TLS certificate…",
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryAmber
                            )
                        }
                    }

                    ControllerPinAuthState.Idle -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(14.dp))
                            Text(
                                text = "Exchanges a 256-bit encrypted UDP key & pins TLS fingerprint",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAuthenticate(hostIp.trim(), activePin) },
                enabled = canSubmit,
                modifier = Modifier.testTag("authenticate_controller_pin_button")
            ) {
                Text(if (authState is ControllerPinAuthState.Authenticated) "Re-Authenticate" else "Authenticate Controller")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isAuthenticating,
                modifier = Modifier.testTag("dismiss_pin_dialog_button")
            ) {
                Text(if (authState is ControllerPinAuthState.Authenticated) "Done" else "Close")
            }
        }
    )
}
