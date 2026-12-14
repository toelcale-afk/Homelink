package com.example.ui

import android.app.Application
import android.view.InputDevice
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.HomeLinkDatabase
import com.example.data.local.HomeLinkRepository
import com.example.data.local.PreferencesRepository
import com.example.data.model.InputTransportMode
import com.example.data.model.SteamHostEntity
import com.example.data.model.StreamPreferences
import com.example.hardware.ShadowCastAudioPassthrough
import com.example.hardware.ShadowCastAudioState
import com.example.hardware.ShadowCastDetector
import com.example.hardware.ShadowCastHardwareStatus
import com.example.input.BluetoothHidController
import com.example.input.BluetoothHidUiState
import com.example.input.DirectInputRouter
import com.example.network.AudioStreamState
import com.example.network.H264StreamTelemetry
import com.example.network.HardwareAudioStreamClient
import com.example.network.HardwareH264StreamClient
import com.example.network.HomeLinkHostClient
import com.example.network.LinuxHostStatus
import com.example.network.LocalNetworkInfo
import com.example.network.LocalNetworkSnapshot
import com.example.network.PairHostResult
import com.example.network.PairedHostSession
import com.example.network.RemoteAppEntry
import com.example.network.UdpInputForwarder
import com.example.network.WakeOnLanSender
import com.example.ui.components.ControllerPinAuthState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HomeLinkTab {
    PLAY,
    STREAM,
    CONNECT,
    SETUP
}

data class H264SessionConfig(
    val host: LinuxHostStatus,
    val appName: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateMbps: Int,
    val sessionToken: String,
    val useTls: Boolean,
    val certSha256: String?
)

class HomeLinkViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val DIRECT_CABLE_HOST_IP = "10.42.0.1"
        const val HOTSPOT_HOST_IP = "10.43.0.1" // Steam Machine's own Wi-Fi hotspot (homelink-host-linux.sh --hotspot)
        const val RECONNECT_ATTEMPTS = 36
        const val RECONNECT_INTERVAL_MS = 5000L
    }

    private val database = HomeLinkDatabase.getInstance(application)
    private val repository = HomeLinkRepository(
        dao = database.homeLinkDao(),
        preferencesRepository = PreferencesRepository(application)
    )

    val bluetoothHidController = BluetoothHidController(application)
    val udpInputForwarder = UdpInputForwarder()
    val inputRouter = DirectInputRouter(
        bluetoothHidController = bluetoothHidController,
        udpInputForwarder = udpInputForwarder
    )
    private val shadowCastDetector = ShadowCastDetector(application)
    private val shadowCastAudioPassthrough = ShadowCastAudioPassthrough(application)
    private val linuxHostClient = HomeLinkHostClient()
    private val h264StreamClient = HardwareH264StreamClient()
    private val audioStreamClient = HardwareAudioStreamClient()

    val shadowCastStatus: StateFlow<ShadowCastHardwareStatus> = shadowCastDetector.status
    val shadowCastAudioState: StateFlow<ShadowCastAudioState> = shadowCastAudioPassthrough.state
    val bluetoothHidState: StateFlow<BluetoothHidUiState> = bluetoothHidController.state
    val activeTransport: StateFlow<InputTransportMode> = inputRouter.activeTransport
    val cableConnectedEndpoint: StateFlow<String?> = inputRouter.cableConnectedEndpoint
    val lastTelemetry: StateFlow<String> = inputRouter.lastTelemetry

    val savedHosts: StateFlow<List<SteamHostEntity>> = repository.hosts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val preferences: StateFlow<StreamPreferences> = repository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StreamPreferences()
    )

    private val _selectedTab = MutableStateFlow(HomeLinkTab.PLAY)
    val selectedTab: StateFlow<HomeLinkTab> = _selectedTab.asStateFlow()

    private val _isShadowCastActive = MutableStateFlow(false)
    val isShadowCastActive: StateFlow<Boolean> = _isShadowCastActive.asStateFlow()

    private val _isFullscreenPlay = MutableStateFlow(false)
    val isFullscreenPlay: StateFlow<Boolean> = _isFullscreenPlay.asStateFlow()

    private val _isPointerLocked = MutableStateFlow(false)
    val isPointerLocked: StateFlow<Boolean> = _isPointerLocked.asStateFlow()

    private val _networkSnapshot = MutableStateFlow(LocalNetworkInfo.inspect(application))
    val networkSnapshot: StateFlow<LocalNetworkSnapshot> = _networkSnapshot.asStateFlow()

    private val _connectedGamepads = MutableStateFlow<List<String>>(emptyList())
    val connectedGamepads: StateFlow<List<String>> = _connectedGamepads.asStateFlow()

    // Moonlight-style Linux Host streaming state
    private val _discoveredLinuxHosts = MutableStateFlow<List<LinuxHostStatus>>(emptyList())
    val discoveredLinuxHosts: StateFlow<List<LinuxHostStatus>> = _discoveredLinuxHosts.asStateFlow()

    private val _isScanningLinuxHosts = MutableStateFlow(false)
    val isScanningLinuxHosts: StateFlow<Boolean> = _isScanningLinuxHosts.asStateFlow()

    private val _activeLinuxHost = MutableStateFlow<LinuxHostStatus?>(null)
    val activeLinuxHost: StateFlow<LinuxHostStatus?> = _activeLinuxHost.asStateFlow()

    private val _remoteApps = MutableStateFlow<List<RemoteAppEntry>>(emptyList())
    val remoteApps: StateFlow<List<RemoteAppEntry>> = _remoteApps.asStateFlow()

    private val _activeH264Session = MutableStateFlow<H264SessionConfig?>(null)
    val activeH264Session: StateFlow<H264SessionConfig?> = _activeH264Session.asStateFlow()

    private val _h264Telemetry = MutableStateFlow<H264StreamTelemetry?>(null)
    val h264Telemetry: StateFlow<H264StreamTelemetry?> = _h264Telemetry.asStateFlow()

    private val _streamAudioState = MutableStateFlow<AudioStreamState>(AudioStreamState.Idle)
    val streamAudioState: StateFlow<AudioStreamState> = _streamAudioState.asStateFlow()

    private val _isStreamAudioMuted = MutableStateFlow(false)
    val isStreamAudioMuted: StateFlow<Boolean> = _isStreamAudioMuted.asStateFlow()

    private val _isShadowCastAudioMuted = MutableStateFlow(false)
    val isShadowCastAudioMuted: StateFlow<Boolean> = _isShadowCastAudioMuted.asStateFlow()

    private val _controllerPinAuthState = MutableStateFlow<ControllerPinAuthState>(ControllerPinAuthState.Idle)
    val controllerPinAuthState: StateFlow<ControllerPinAuthState> = _controllerPinAuthState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var scanHostsJob: Job? = null
    private var h264StreamJob: Job? = null
    private var audioStreamJob: Job? = null
    private val pairedSessions = mutableMapOf<String, PairedHostSession>()
    private val pairedSessionStore = com.example.data.local.PairedSessionStore(application)
    private var attachedH264Surface: Surface? = null
    private var failedPinAttempts: Int = 0
    private var pinLockoutUntilMs: Long = 0L

    init {
        shadowCastDetector.startMonitoring()
        refreshEnvironmentInfo()
        reconnectRememberedHosts()
        viewModelScope.launch {
            preferences.collect { prefs ->
                inputRouter.mouseSensitivity = prefs.mouseSensitivity
                inputRouter.scrollSpeed = prefs.scrollSpeed
            }
        }
    }

    fun rescanShadowCast() {
        val snapshot = shadowCastDetector.scanNow()
        if (snapshot.isDetected) {
            showMessage("Detected ${snapshot.primaryDeviceName} — ready to watch!")
        } else {
            showMessage("No ShadowCast USB-C capture device found yet. Check HDMI & USB-C plugs.")
        }
    }

    fun resetPinAuthFailure() {
        if (_controllerPinAuthState.value is ControllerPinAuthState.Failed) {
            _controllerPinAuthState.value = ControllerPinAuthState.Idle
        }
    }

    /**
     * Authenticates the Chromebook controller connection against the Steam Machine using a
     * 4-digit PIN over TLS, pins the host's SHA-256 certificate, and immediately activates
     * encrypted UDP controller packets (HL1E). Includes brute-force lockout protection.
     */
    fun authenticateControllerWithPin(ipAddress: String, pin: String) {
        val cleanIp = ipAddress.trim()
        val cleanPin = pin.trim()
        if (cleanIp.isBlank()) {
            _controllerPinAuthState.value = ControllerPinAuthState.Failed("Enter your Steam Machine IP (e.g., 10.42.0.1).")
            return
        }
        if (cleanPin.length != 4 || !cleanPin.all(Char::isDigit)) {
            _controllerPinAuthState.value = ControllerPinAuthState.Failed("PIN must be exactly 4 digits.")
            return
        }
        val now = System.currentTimeMillis()
        if (now < pinLockoutUntilMs) {
            val waitSec = ((pinLockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
            _controllerPinAuthState.value = ControllerPinAuthState.Failed("Too many failed PIN attempts. Wait ${waitSec}s and try again.")
            return
        }

        _controllerPinAuthState.value = ControllerPinAuthState.Authenticating
        viewModelScope.launch {
            val status = linuxHostClient.fetchStatus(cleanIp)
            if (status == null) {
                _controllerPinAuthState.value = ControllerPinAuthState.Failed(
                    "Could not reach HomeLink Host at $cleanIp:47995. Open HomeLink Host on your Steam Machine first."
                )
                return@launch
            }
            when (
                val res = linuxHostClient.pairWithPin(
                    ipAddress = cleanIp,
                    pin = cleanPin,
                    apiPort = status.apiPort,
                    useTls = status.isTlsEnabled,
                    expectedCertSha256 = status.certSha256.ifBlank { null }
                )
            ) {
                is PairHostResult.Paired -> {
                    failedPinAttempts = 0
                    val session = res.session
                    rememberPairing(cleanIp, session)
                    refreshActiveStreamSession(cleanIp, session)
                    val refreshed = status.copy(
                        isPaired = true,
                        isTlsEnabled = session.isTlsEnabled,
                        certSha256 = session.certSha256
                    )
                    _activeLinuxHost.value = refreshed
                    _discoveredLinuxHosts.update { list ->
                        if (list.any { it.ipAddress == cleanIp }) {
                            list.map { if (it.ipAddress == cleanIp) refreshed else it }
                        } else {
                            list + refreshed
                        }
                    }
                    // Immediately link encrypted UDP controller input using the paired 256-bit key
                    inputRouter.connectDirectCable(
                        ip = cleanIp,
                        port = status.inputPort,
                        udpKeyHex = session.udpKeyHex
                    )
                    updatePreferences {
                        it.copy(
                            preferredTransport = InputTransportMode.DIRECT_CABLE_UDP,
                            lastDirectCableIp = cleanIp,
                            lastDirectCablePort = status.inputPort
                        )
                    }
                    val shortFp = session.certSha256.take(12).uppercase().ifBlank { "SESSION" }
                    _controllerPinAuthState.value = ControllerPinAuthState.Authenticated(
                        hostLabel = session.hostname,
                        ipAddress = cleanIp,
                        isTlsEncrypted = session.isTlsEnabled,
                        certFingerprintShort = shortFp
                    )
                    showMessage("Controller authenticated & encrypted with ${session.hostname}!")
                }
                is PairHostResult.Rejected -> {
                    failedPinAttempts++
                    if (failedPinAttempts >= 5) {
                        pinLockoutUntilMs = System.currentTimeMillis() + 15_000L
                        failedPinAttempts = 0
                        _controllerPinAuthState.value = ControllerPinAuthState.Failed(
                            "5 invalid PIN attempts — locked for 15 seconds for security."
                        )
                    } else {
                        _controllerPinAuthState.value = ControllerPinAuthState.Failed(
                            "${res.message} (${5 - failedPinAttempts} attempts remaining)"
                        )
                    }
                }
                is PairHostResult.Error -> {
                    _controllerPinAuthState.value = ControllerPinAuthState.Failed(res.message)
                }
            }
        }
    }

    fun selectTab(tab: HomeLinkTab) {
        _selectedTab.value = tab
        if (tab != HomeLinkTab.PLAY && tab != HomeLinkTab.STREAM) {
            _isFullscreenPlay.value = false
            _isPointerLocked.value = false
        }
    }

    fun startShadowCastAudio() {
        shadowCastAudioPassthrough.setMuted(_isShadowCastAudioMuted.value)
        shadowCastAudioPassthrough.start()
    }

    fun stopShadowCastAudio() {
        shadowCastAudioPassthrough.stop()
    }

    fun toggleShadowCastAudioMute() {
        val next = !_isShadowCastAudioMuted.value
        _isShadowCastAudioMuted.value = next
        shadowCastAudioPassthrough.setMuted(next)
    }

    fun toggleStreamAudioMute() {
        val next = !_isStreamAudioMuted.value
        _isStreamAudioMuted.value = next
        audioStreamClient.isMuted = next
    }

    fun setShadowCastActive(active: Boolean) {
        _isShadowCastActive.value = active
        if (!active) {
            shadowCastAudioPassthrough.stop()
            _isFullscreenPlay.value = false
            _isPointerLocked.value = false
        }
    }

    fun setFullscreenPlay(fullscreen: Boolean) {
        _isFullscreenPlay.value = fullscreen
    }

    fun setPointerLocked(locked: Boolean) {
        _isPointerLocked.value = locked
    }

    fun setTransportMode(mode: InputTransportMode) {
        inputRouter.setTransport(mode)
        updatePreferences { it.copy(preferredTransport = mode) }
    }

    fun activateBluetoothHid() {
        setTransportMode(InputTransportMode.BLUETOOTH_HID)
        bluetoothHidController.activate()
    }

    fun connectBluetoothHost(address: String) {
        setTransportMode(InputTransportMode.BLUETOOTH_HID)
        bluetoothHidController.connectToHost(address)
    }

    fun disconnectBluetoothHost() {
        bluetoothHidController.disconnectHost()
    }

    fun connectDirectCable(ip: String, port: Int) {
        val cleanIp = ip.trim()
        if (cleanIp.isBlank()) {
            showMessage("Enter your Steam Machine direct cable IP (default 10.42.0.1).")
            return
        }
        val validPort = port.coerceIn(1, 65535)
        // HomeLink Host only accepts encrypted input from a PIN-paired client.
        val session = pairedSessions[cleanIp]
        if (session == null || session.udpKeyHex.isBlank()) {
            showMessage("Pair with the 4-digit PIN shown in HomeLink Host first, so input to $cleanIp is encrypted.")
            return
        }
        inputRouter.connectDirectCable(cleanIp, validPort, session.udpKeyHex)
        updatePreferences {
            it.copy(
                preferredTransport = InputTransportMode.DIRECT_CABLE_UDP,
                lastDirectCableIp = cleanIp,
                lastDirectCablePort = validPort
            )
        }
        showMessage("Direct cable input linked to $cleanIp:$validPort")
    }

    fun disconnectDirectCable() {
        inputRouter.disconnectDirectCable()
        showMessage("Direct cable input disconnected.")
    }

    // === Remembered pairings: pair once, reconnect automatically ===

    private fun rememberPairing(ipAddress: String, session: PairedHostSession) {
        // One pairing per host: drop older entries for the same host (same pinned certificate)
        if (session.certSha256.isNotBlank()) {
            pairedSessions.entries.removeAll { it.key != ipAddress && it.value.certSha256 == session.certSha256 }
        }
        pairedSessions[ipAddress] = session.copy(ipAddress = ipAddress)
        pairedSessionStore.save(pairedSessions.values)
    }

    private fun forgetPairing(ipAddress: String) {
        if (pairedSessions.remove(ipAddress) != null) {
            pairedSessionStore.save(pairedSessions.values)
        }
    }

    /**
     * On app start, reconnects to every host paired before, with no PIN: checks the saved token is
     * still accepted (the host can forget devices), then selects the host and links encrypted input.
     */
    private fun reconnectRememberedHosts() {
        val saved = pairedSessionStore.load()
        if (saved.isEmpty()) return
        saved.forEach { pairedSessions[it.ipAddress] = it }
        viewModelScope.launch {
            // Keep trying for a few minutes, so it also connects when the Steam Machine boots after the app opens
            repeat(RECONNECT_ATTEMPTS) {
                if (tryReconnectOnce()) return@launch
                kotlinx.coroutines.delay(RECONNECT_INTERVAL_MS)
            }
        }
    }

    private suspend fun tryReconnectOnce(): Boolean {
        if (_activeLinuxHost.value?.isPaired == true) return true
        // The direct cable and the Steam Machine's own hotspot come first: no router, internet or DNS
        val candidates = (listOf(DIRECT_CABLE_HOST_IP, HOTSPOT_HOST_IP) + pairedSessions.keys).distinct()
        for (ip in candidates) {
            val probe = linuxHostClient.fetchStatus(ipAddress = ip) ?: continue
            val session = pairedSessions[ip]
                ?: pairedSessions.values.firstOrNull {
                    it.certSha256.isNotBlank() && it.certSha256.equals(probe.certSha256, ignoreCase = true)
                }
                ?: continue
            val status = linuxHostClient.fetchStatus(
                ipAddress = ip,
                sessionToken = session.sessionToken,
                expectedCertSha256 = session.certSha256.ifBlank { null }
            ) ?: continue
            if (!status.isPaired) {
                forgetPairing(session.ipAddress) // host forgot this device: a new PIN is needed
                continue
            }
            rememberPairing(ip, session)
            onRememberedHostOnline(status, session.copy(ipAddress = ip))
            return true
        }
        return false
    }

    private fun onRememberedHostOnline(status: LinuxHostStatus, session: PairedHostSession) {
        val paired = status.copy(isPaired = true, isTlsEnabled = session.isTlsEnabled, certSha256 = session.certSha256)
        _discoveredLinuxHosts.update { list ->
            if (list.any { it.ipAddress == paired.ipAddress }) {
                list.map { if (it.ipAddress == paired.ipAddress) paired else it }
            } else {
                list + paired
            }
        }
        selectLinuxHost(paired)
        if (bluetoothHidState.value !is BluetoothHidUiState.Connected) {
            inputRouter.connectDirectCable(
                ip = paired.ipAddress,
                port = paired.inputPort,
                udpKeyHex = session.udpKeyHex
            )
        }
        showMessage("Reconnected to ${session.hostname.ifBlank { paired.hostname }} (no PIN needed)")
    }

    /** A discovered host whose certificate matches a saved pairing is the same Steam Machine, maybe on a new IP. */
    private fun adoptRememberedPairing(found: LinuxHostStatus) {
        if (pairedSessions.containsKey(found.ipAddress) || found.certSha256.isBlank()) return
        val match = pairedSessions.values.firstOrNull { it.certSha256.equals(found.certSha256, ignoreCase = true) } ?: return
        viewModelScope.launch {
            val status = linuxHostClient.fetchStatus(
                ipAddress = found.ipAddress,
                sessionToken = match.sessionToken,
                expectedCertSha256 = match.certSha256
            ) ?: return@launch
            if (status.isPaired) {
                rememberPairing(found.ipAddress, match)
                onRememberedHostOnline(status, match.copy(ipAddress = found.ipAddress))
            }
        }
    }

    // === Moonlight-style Linux Host Discovery, PIN Pairing & Hardware H.264 Stream ===

    fun scanForLinuxHosts() {
        scanHostsJob?.cancel()
        _isScanningLinuxHosts.value = true
        _discoveredLinuxHosts.value = emptyList()

        scanHostsJob = viewModelScope.launch {
            linuxHostClient.listenForLinuxHosts(durationMs = 4500L)
                .catch { _isScanningLinuxHosts.value = false }
                .collect { found ->
                    _discoveredLinuxHosts.update { existing ->
                        if (existing.any { it.ipAddress == found.ipAddress }) existing else existing + found
                    }
                    adoptRememberedPairing(found)
                }
            _isScanningLinuxHosts.value = false
            val count = _discoveredLinuxHosts.value.size
            if (count == 0) {
                showMessage("No HomeLink Linux Hosts replied yet. Start homelink-host-linux.sh on your Steam Machine or enter its IP.")
            } else {
                showMessage("Found $count HomeLink Linux Host${if (count == 1) "" else "s"}!")
            }
        }
    }

    fun probeLinuxHost(ipAddress: String) {
        val cleanIp = ipAddress.trim()
        if (cleanIp.isBlank()) {
            showMessage("Enter your Steam Machine IP (e.g., 10.42.0.1).")
            return
        }
        viewModelScope.launch {
            val savedSession = pairedSessions[cleanIp]
            val status = linuxHostClient.fetchStatus(
                ipAddress = cleanIp,
                sessionToken = savedSession?.sessionToken,
                expectedCertSha256 = savedSession?.certSha256
            )
            if (status == null) {
                showMessage("No HomeLink Host responded at $cleanIp:47995. Click HomeLink Host in Steam first.")
            } else {
                selectLinuxHost(status)
                val secLabel = if (status.isTlsEnabled) "TLS Encrypted" else "Direct"
                showMessage("Connected to ${status.hostname} ($secLabel • ${status.encoder} • ${status.latencyMs}ms)")
            }
        }
    }

    fun selectLinuxHost(status: LinuxHostStatus) {
        _activeLinuxHost.value = status
        viewModelScope.launch {
            val savedSession = pairedSessions[status.ipAddress]
            _remoteApps.value = linuxHostClient.fetchApps(
                ipAddress = status.ipAddress,
                apiPort = status.apiPort,
                useTls = status.isTlsEnabled,
                expectedCertSha256 = savedSession?.certSha256 ?: status.certSha256.ifBlank { null }
            )
        }
    }

    fun pairLinuxHost(host: LinuxHostStatus, pin: String) {
        viewModelScope.launch {
            when (
                val res = linuxHostClient.pairWithPin(
                    ipAddress = host.ipAddress,
                    pin = pin,
                    apiPort = host.apiPort,
                    useTls = host.isTlsEnabled,
                    expectedCertSha256 = host.certSha256.ifBlank { null }
                )
            ) {
                is PairHostResult.Paired -> {
                    val session = res.session
                    rememberPairing(host.ipAddress, session)
                    refreshActiveStreamSession(host.ipAddress, session)
                    val refreshed = linuxHostClient.fetchStatus(
                        ipAddress = host.ipAddress,
                        apiPort = host.apiPort,
                        sessionToken = session.sessionToken,
                        expectedCertSha256 = session.certSha256.ifBlank { null }
                    ) ?: host.copy(
                        isPaired = true,
                        isTlsEnabled = session.isTlsEnabled,
                        certSha256 = session.certSha256
                    )
                    _activeLinuxHost.value = refreshed
                    _discoveredLinuxHosts.update { list ->
                        list.map { if (it.ipAddress == host.ipAddress) refreshed else it }
                    }
                    val encNote = if (session.isTlsEnabled) "TLS + Encrypted Input active" else "Encrypted Input active"
                    showMessage("Paired with ${session.hostname}! ($encNote)")
                }
                is PairHostResult.Rejected -> showMessage(res.message)
                is PairHostResult.Error -> showMessage(res.message)
            }
        }
    }

    fun launchAndStreamApp(
        host: LinuxHostStatus,
        app: RemoteAppEntry,
        width: Int,
        height: Int,
        fps: Int,
        bitrateMbps: Int
    ) {
        val session = pairedSessions[host.ipAddress]
        if (session == null || session.sessionToken.isBlank()) {
            showMessage("Tap Pair PIN first and enter the 4-digit PIN shown in the HomeLink Host Steam App.")
            return
        }
        viewModelScope.launch {
            linuxHostClient.launchApp(
                ipAddress = host.ipAddress,
                appId = app.id,
                apiPort = host.apiPort,
                sessionToken = session.sessionToken,
                useTls = session.isTlsEnabled,
                expectedCertSha256 = session.certSha256.ifBlank { null }
            )
        }
        // If Bluetooth HID isn't connected, automatically route encrypted keyboard & mouse over UDP
        if (bluetoothHidState.value !is BluetoothHidUiState.Connected) {
            inputRouter.connectDirectCable(
                ip = host.ipAddress,
                port = host.inputPort,
                udpKeyHex = session.udpKeyHex
            )
        }
        _h264Telemetry.value = H264StreamTelemetry.Connecting
        _activeH264Session.value = H264SessionConfig(
            host = host,
            appName = app.name,
            width = width,
            height = height,
            fps = fps,
            bitrateMbps = bitrateMbps,
            sessionToken = session.sessionToken,
            useTls = session.isTlsEnabled,
            certSha256 = session.certSha256.ifBlank { null }
        )
    }

    /**
     * A new PIN pairing replaces the host's session token (the host forgets old tokens when it
     * restarts). Point an open stream at the new token so it isn't rejected, and reconnect it.
     */
    private fun refreshActiveStreamSession(ipAddress: String, session: PairedHostSession) {
        val config = _activeH264Session.value ?: return
        if (config.host.ipAddress != ipAddress) return
        _activeH264Session.value = config.copy(
            sessionToken = session.sessionToken,
            useTls = session.isTlsEnabled,
            certSha256 = session.certSha256.ifBlank { null }
        )
        attachedH264Surface?.takeIf { it.isValid }?.let { attachH264Surface(it) }
    }

    /**
     * Keeps Wi-Fi out of power-save and in its low-latency mode while video plays (phones mostly;
     * a no-op where the system does not support it).
     */
    private val streamWifiLock: android.net.wifi.WifiManager.WifiLock? by lazy {
        runCatching {
            val wifi = getApplication<Application>().applicationContext
                .getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            val mode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifi.createWifiLock(mode, "HomeLink:stream").apply { setReferenceCounted(false) }
        }.getOrNull()
    }

    fun attachH264Surface(surface: Surface) {
        attachedH264Surface = surface
        runCatching { streamWifiLock?.acquire() }
        val stored = _activeH264Session.value ?: return
        // Always stream with the newest pairing for this host, never a token from an older pairing
        val latest = pairedSessions[stored.host.ipAddress]
        val config = if (latest != null && latest.sessionToken.isNotBlank()) {
            stored.copy(
                sessionToken = latest.sessionToken,
                useTls = latest.isTlsEnabled,
                certSha256 = latest.certSha256.ifBlank { null }
            )
        } else {
            stored
        }
        _h264Telemetry.value = H264StreamTelemetry.Connecting
        h264StreamJob?.cancel()
        h264StreamJob = viewModelScope.launch {
            h264StreamClient.streamToSurface(
                hostIp = config.host.ipAddress,
                h264Port = config.host.h264Port,
                width = config.width,
                height = config.height,
                fps = config.fps,
                bitrateMbps = config.bitrateMbps,
                sessionToken = config.sessionToken,
                useTls = config.useTls,
                expectedCertSha256 = config.certSha256,
                surface = surface
            ).collect { telemetry ->
                _h264Telemetry.value = telemetry
            }
        }
        audioStreamJob?.cancel()
        audioStreamJob = viewModelScope.launch {
            audioStreamClient.isMuted = _isStreamAudioMuted.value
            audioStreamClient.streamAudio(
                hostIp = config.host.ipAddress,
                audioPort = config.host.audioPort,
                sessionToken = config.sessionToken,
                useTls = config.useTls,
                expectedCertSha256 = config.certSha256
            ).collect { state ->
                _streamAudioState.value = state
            }
        }
    }

    fun detachH264Surface() {
        attachedH264Surface = null
        runCatching { streamWifiLock?.takeIf { it.isHeld }?.release() }
        h264StreamJob?.cancel()
        h264StreamJob = null
        audioStreamJob?.cancel()
        audioStreamJob = null
        _streamAudioState.value = AudioStreamState.Idle
    }

    fun stopH264Stream() {
        detachH264Surface()
        _activeH264Session.value = null
        _h264Telemetry.value = null
        _streamAudioState.value = AudioStreamState.Idle
        _isFullscreenPlay.value = false
        _isPointerLocked.value = false
    }

    fun saveDirectMachine(name: String, ip: String, port: Int, macAddress: String) {
        val cleanName = name.trim().ifBlank { "Steam Machine" }
        val cleanIp = ip.trim()
        if (cleanIp.isBlank()) {
            showMessage("Enter an IP address before saving.")
            return
        }
        val cleanMac = macAddress.trim().uppercase()
        if (cleanMac.isNotBlank() && !WakeOnLanSender.isValidMac(cleanMac)) {
            showMessage("MAC address should look like AA:BB:CC:DD:EE:FF.")
            return
        }
        viewModelScope.launch {
            val existing = repository.findHostByIp(cleanIp)
            val entity = (existing ?: SteamHostEntity(name = cleanName, ipAddress = cleanIp)).copy(
                name = cleanName,
                ipAddress = cleanIp,
                inputPort = port.coerceIn(1, 65535),
                macAddress = cleanMac
            )
            repository.saveHost(entity)
            showMessage("Saved $cleanName ($cleanIp)")
        }
    }

    fun deleteSavedHost(host: SteamHostEntity) {
        viewModelScope.launch {
            repository.deleteHost(host.id)
            showMessage("Removed ${host.name}")
        }
    }

    fun sendWakeOnLan(host: SteamHostEntity) {
        if (host.macAddress.isBlank()) {
            showMessage("Add ${host.name}'s MAC address to use Wake-on-LAN.")
            return
        }
        viewModelScope.launch {
            val broadcast = _networkSnapshot.value.broadcastAddress
            when (val res = WakeOnLanSender.sendMagicPacket(host.macAddress, broadcast)) {
                is WakeOnLanSender.WolResult.Sent ->
                    showMessage("Wake-on-LAN packet sent to ${res.macAddress}")
                is WakeOnLanSender.WolResult.InvalidMac ->
                    showMessage("Invalid MAC address format (${res.rawMac}).")
                is WakeOnLanSender.WolResult.Error ->
                    showMessage("Wake-on-LAN failed: ${res.message}")
            }
        }
    }

    fun refreshEnvironmentInfo() {
        _networkSnapshot.value = LocalNetworkInfo.inspect(getApplication())
        _connectedGamepads.value = detectAttachedGamepads()
    }

    private fun detectAttachedGamepads(): List<String> {
        val devices = mutableListOf<String>()
        try {
            for (deviceId in InputDevice.getDeviceIds()) {
                val device = InputDevice.getDevice(deviceId) ?: continue
                val sources = device.sources
                val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                if (isGamepad && !device.name.isNullOrBlank()) {
                    devices.add(device.name)
                }
            }
        } catch (_: Exception) {
        }
        return devices.distinct()
    }

    fun updatePreferences(transform: (StreamPreferences) -> StreamPreferences) {
        viewModelScope.launch {
            repository.updatePreferences(transform)
        }
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { streamWifiLock?.takeIf { it.isHeld }?.release() }
        shadowCastDetector.stopMonitoring()
        shadowCastAudioPassthrough.stop()
        stopH264Stream()
        scanHostsJob?.cancel()
        inputRouter.release()
    }
}
