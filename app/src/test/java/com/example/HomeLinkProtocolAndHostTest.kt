package com.example

import android.view.KeyEvent
import com.example.hardware.ShadowCastDetector
import com.example.input.HidKeyMapper
import com.example.network.HomeLinkCrypto
import com.example.network.HomeLinkHostClient
import com.example.network.LinuxHostBundleProvider
import com.example.network.PairHostResult
import com.example.network.UdpInputForwarder
import com.example.network.WakeOnLanSender
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeLinkProtocolAndHostTest {

    private fun extractBlock(startMarker: String, endMarker: String): String {
        val script = LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT
        val startIdx = script.indexOf(startMarker)
        val endIdx = script.indexOf(endMarker)
        assertTrue("Missing start marker: $startMarker", startIdx >= 0)
        assertTrue("Missing end marker: $endMarker", endIdx > startIdx)
        return script.substring(startIdx + startMarker.length, endIdx)
    }

    private fun extractEmbeddedServerPy(): String = extractBlock(
        "cat << 'HOMELINK_PY_EOF' > \"\${INSTALL_DIR}/homelink_server.py\"\n",
        "\nHOMELINK_PY_EOF\n"
    )

    private fun extractEmbeddedGuiPy(): String = extractBlock(
        "cat << 'HOMELINK_GUI_EOF' > \"\${INSTALL_DIR}/homelink_gui.py\"\n",
        "\nHOMELINK_GUI_EOF\n"
    )

    private fun extractEmbeddedSteamPy(): String = extractBlock(
        "cat << 'HOMELINK_STEAM_EOF' > \"\${INSTALL_DIR}/add_to_steam.py\"\n",
        "\nHOMELINK_STEAM_EOF\n"
    )

    @Test
    fun linuxInstallerAndEmbeddedPythonApps_haveValidSyntax() {
        val tmpDir = Files.createTempDirectory("homelink_syntax_").toFile()
        try {
            val shFile = File(tmpDir, "homelink-host-linux.sh").apply {
                writeText(LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT)
            }
            val bashProc = ProcessBuilder("bash", "-n", shFile.absolutePath)
                .redirectErrorStream(true)
                .start()
            val bashOut = bashProc.inputStream.bufferedReader().readText()
            assertTrue("bash -n timed out", bashProc.waitFor(10, TimeUnit.SECONDS))
            assertEquals("Bash syntax error:\n$bashOut", 0, bashProc.exitValue())

            val scripts = mapOf(
                "homelink_server.py" to extractEmbeddedServerPy(),
                "homelink_gui.py" to extractEmbeddedGuiPy(),
                "add_to_steam.py" to extractEmbeddedSteamPy()
            )
            scripts.forEach { (name, content) ->
                val pyFile = File(tmpDir, name).apply { writeText(content) }
                val pyProc = ProcessBuilder("python3", "-m", "py_compile", pyFile.absolutePath)
                    .redirectErrorStream(true)
                    .start()
                val pyOut = pyProc.inputStream.bufferedReader().readText()
                assertTrue("py_compile timed out for $name", pyProc.waitFor(10, TimeUnit.SECONDS))
                assertEquals("Python syntax error in $name:\n$pyOut", 0, pyProc.exitValue())
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun addToSteamScript_createsAndUpdatesValidBinaryShortcutsVdf() {
        val tmpDir = Files.createTempDirectory("homelink_steam_vdf_").toFile()
        try {
            val steamPy = File(tmpDir, "add_to_steam.py").apply {
                writeText(extractEmbeddedSteamPy())
            }
            val fakeSteamRoot = File(tmpDir, "Steam")
            val userConfigDir = File(fakeSteamRoot, "userdata/12345678/config").apply { mkdirs() }
            val vdfFile = File(userConfigDir, "shortcuts.vdf")

            // First run: create shortcuts.vdf from scratch
            val run1 = ProcessBuilder(
                "python3", steamPy.absolutePath,
                "/home/deck/.local/bin/homelink-steam-app",
                "/home/deck/.local/share/homelink-host",
                "/home/deck/.local/share/icons/hicolor/scalable/apps/homelink-host.svg",
                fakeSteamRoot.absolutePath
            ).redirectErrorStream(true).start()
            val out1 = run1.inputStream.bufferedReader().readText()
            assertTrue(run1.waitFor(10, TimeUnit.SECONDS))
            assertEquals("add_to_steam run 1 failed:\n$out1", 0, run1.exitValue())
            assertTrue("shortcuts.vdf should be created", vdfFile.exists() && vdfFile.length() > 50)

            // Second run: idempotent update & .bak creation without duplicating HomeLink Host
            val run2 = ProcessBuilder(
                "python3", steamPy.absolutePath,
                "/home/deck/.local/bin/homelink-steam-app",
                "/home/deck/.local/share/homelink-host",
                "/home/deck/.local/share/icons/hicolor/scalable/apps/homelink-host.svg",
                fakeSteamRoot.absolutePath
            ).redirectErrorStream(true).start()
            assertTrue(run2.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, run2.exitValue())
            assertTrue("shortcuts.vdf.bak backup should be created", File(userConfigDir, "shortcuts.vdf.bak").exists())

            // Verify binary VDF parses cleanly with exactly 1 shortcut named 'HomeLink Host'
            val verifyCode = """
                import sys
                sys.path.insert(0, ${"'${tmpDir.absolutePath}'"})
                import add_to_steam
                with open(${"'${vdfFile.absolutePath}'"}, 'rb') as f:
                    parsed, _ = add_to_steam.parse_vdf_map(f.read(), 0)
                sc = parsed['shortcuts']
                assert len(sc) == 1, f'Expected 1 shortcut, got {len(sc)}'
                assert sc['0']['AppName'] == 'HomeLink Host'
                assert 'homelink-steam-app' in sc['0']['Exe']
                print('VDF_OK')
            """.trimIndent()
            val verifyProc = ProcessBuilder("python3", "-c", verifyCode).redirectErrorStream(true).start()
            val verifyOut = verifyProc.inputStream.bufferedReader().readText()
            assertTrue(verifyProc.waitFor(10, TimeUnit.SECONDS))
            assertEquals("VDF verification failed:\n$verifyOut", 0, verifyProc.exitValue())
            assertTrue(verifyOut.contains("VDF_OK"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun liveEncryptedLinuxHost_endToEndTlsPairingTokenAndEncryptedUdp() = runBlocking {
        val tmpDir = Files.createTempDirectory("homelink_e2e_tls_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply {
            writeText(extractEmbeddedServerPy())
        }

        val pb = ProcessBuilder("python3", pyFile.absolutePath, "--pin", "7419")
            .redirectErrorStream(true)
        pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
        val serverProc = pb.start()

        try {
            val client = HomeLinkHostClient()

            // Wait up to 5 seconds for TLS cert generation + HTTPS :47995 bind
            var initialStatus = client.fetchStatus("127.0.0.1")
            var attempts = 0
            while (initialStatus == null && attempts < 25) {
                Thread.sleep(200)
                initialStatus = client.fetchStatus("127.0.0.1")
                attempts++
            }
            assertNotNull("HomeLink Linux Host failed to start on 127.0.0.1:47995", initialStatus)
            val status = initialStatus!!
            assertTrue("Hostname should not be blank", status.hostname.isNotBlank())
            assertFalse("Client should not be paired yet", status.isPaired)

            // Unpaired launch MUST be rejected (401 Unauthorized)
            val unauthorizedLaunch = client.launchApp(
                ipAddress = "127.0.0.1",
                appId = "desktop",
                sessionToken = null,
                useTls = status.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null }
            )
            assertFalse("Unpaired launchApp must be rejected", unauthorizedLaunch)

            // Wrong PIN MUST be rejected
            val badPair = client.pairWithPin(
                ipAddress = "127.0.0.1",
                pin = "0000",
                useTls = status.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null }
            )
            assertTrue("Wrong PIN should return Rejected, got $badPair", badPair is PairHostResult.Rejected)

            // Valid PIN (7419) MUST succeed and return sessionToken + udpKeyHex
            val goodPair = client.pairWithPin(
                ipAddress = "127.0.0.1",
                pin = "7419",
                useTls = status.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null }
            )
            assertTrue("Valid PIN 7419 should return Paired, got $goodPair", goodPair is PairHostResult.Paired)
            val session = (goodPair as PairHostResult.Paired).session
            assertEquals(64, session.sessionToken.length)
            assertEquals(64, session.udpKeyHex.length)

            // Fetch status with session token -> paired == true
            val pairedStatus = client.fetchStatus(
                ipAddress = "127.0.0.1",
                sessionToken = session.sessionToken,
                expectedCertSha256 = session.certSha256.ifBlank { null }
            )
            assertNotNull(pairedStatus)
            assertTrue("Status should now report paired=true", pairedStatus!!.isPaired)

            // Fetch apps & launch desktop with valid session token
            val apps = client.fetchApps(
                ipAddress = "127.0.0.1",
                useTls = session.isTlsEnabled,
                expectedCertSha256 = session.certSha256.ifBlank { null }
            )
            assertEquals(3, apps.size)
            assertTrue(
                "Authorized launchApp should succeed",
                client.launchApp(
                    ipAddress = "127.0.0.1",
                    appId = "desktop",
                    sessionToken = session.sessionToken,
                    useTls = session.isTlsEnabled,
                    expectedCertSha256 = session.certSha256.ifBlank { null }
                )
            )

            // Verify pinned TLS H.264 stream socket (:47996) accepts authenticated handshake
            val streamSock: Socket = if (session.isTlsEnabled) {
                val factory = HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
                (factory.createSocket() as SSLSocket).apply {
                    connect(InetSocketAddress("127.0.0.1", HomeLinkHostClient.DEFAULT_H264_PORT), 2000)
                    startHandshake()
                }
            } else {
                Socket().apply {
                    connect(InetSocketAddress("127.0.0.1", HomeLinkHostClient.DEFAULT_H264_PORT), 2000)
                }
            }
            streamSock.use { sock ->
                assertTrue("Encrypted H.264 stream socket should be connected", sock.isConnected)
                val handshake = JSONObject()
                    .put("w", 1280)
                    .put("h", 720)
                    .put("fps", 60)
                    .put("mbps", 10)
                    .put("token", session.sessionToken)
                    .toString() + "\n"
                sock.getOutputStream().write(handshake.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
            }

            // If TLS is active, verify a wrong pinned certificate SHA-256 is rejected!
            if (session.isTlsEnabled && session.certSha256.isNotBlank()) {
                val wrongPinStatus = client.fetchStatus(
                    ipAddress = "127.0.0.1",
                    sessionToken = session.sessionToken,
                    expectedCertSha256 = "0".repeat(64)
                )
                assertNull("Mismatched TLS cert fingerprint must be rejected", wrongPinStatus)
            }
        } finally {
            serverProc.destroy()
            serverProc.waitFor(3, TimeUnit.SECONDS)
            if (serverProc.isAlive) serverProc.destroyForcibly()
            tmpDir.deleteRecursively()
        }
    }

    private fun commandExists(name: String): Boolean =
        ProcessBuilder("sh", "-c", "command -v $name").start().waitFor() == 0

    private fun openStream(session: com.example.network.PairedHostSession, token: String): Socket {
        val sock: Socket = if (session.isTlsEnabled) {
            val factory = HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
            (factory.createSocket() as SSLSocket).apply {
                connect(InetSocketAddress("127.0.0.1", HomeLinkHostClient.DEFAULT_H264_PORT), 2000)
                startHandshake()
            }
        } else {
            Socket().apply { connect(InetSocketAddress("127.0.0.1", HomeLinkHostClient.DEFAULT_H264_PORT), 2000) }
        }
        val handshake = JSONObject()
            .put("w", 1280).put("h", 720).put("fps", 30).put("mbps", 5)
            .put("token", token)
            .toString() + "\n"
        sock.getOutputStream().write(handshake.toByteArray(Charsets.UTF_8))
        sock.getOutputStream().flush()
        sock.soTimeout = 15000
        return sock
    }

    /**
     * Pairs with the PIN, then opens the H.264 stream exactly like the app does and checks that
     * real Annex-B video arrives. Also checks that a token from another pairing gets no video.
     * Needs ffmpeg and Xvfb (a virtual X display), and is skipped where they are missing.
     */
    @Test
    fun liveLinuxHost_pairThenStreamDeliversH264Video() = runBlocking {
        org.junit.Assume.assumeTrue("needs ffmpeg and Xvfb", commandExists("ffmpeg") && commandExists("Xvfb"))
        val display = ":87"
        val xvfb = ProcessBuilder("Xvfb", display, "-screen", "0", "1280x800x24")
            .redirectErrorStream(true).redirectOutput(File("/dev/null")).start()
        val tmpDir = Files.createTempDirectory("homelink_e2e_stream_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
        val pb = ProcessBuilder("python3", pyFile.absolutePath, "--pin", "2468")
            .redirectErrorStream(true).redirectOutput(File("/dev/null"))
        pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
        pb.environment()["DISPLAY"] = display
        pb.environment().remove("WAYLAND_DISPLAY")
        pb.environment()["XDG_SESSION_TYPE"] = "x11"
        val serverProc = pb.start()
        try {
            val client = HomeLinkHostClient()
            var status = client.fetchStatus("127.0.0.1")
            var attempts = 0
            while (status == null && attempts < 25) {
                Thread.sleep(200)
                status = client.fetchStatus("127.0.0.1")
                attempts++
            }
            assertNotNull("HomeLink Linux Host failed to start", status)
            val pair = client.pairWithPin(
                ipAddress = "127.0.0.1",
                pin = "2468",
                useTls = status!!.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null }
            )
            assertTrue("Pairing should succeed, got $pair", pair is PairHostResult.Paired)
            val session = (pair as PairHostResult.Paired).session

            // A token the host never issued (e.g. from before a host restart) gets no video
            openStream(session, "f".repeat(64)).use { sock ->
                assertEquals("Unknown token must be refused", -1, sock.getInputStream().read(ByteArray(64)))
            }

            // The freshly paired token gets real H.264 (Annex-B start code + SPS NAL)
            openStream(session, session.sessionToken).use { sock ->
                val input = sock.getInputStream()
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16384)
                val deadline = System.currentTimeMillis() + 15000
                while (buf.size() < 4096 && System.currentTimeMillis() < deadline) {
                    val n = input.read(chunk)
                    if (n == -1) break
                    buf.write(chunk, 0, n)
                }
                val bytes = buf.toByteArray()
                assertTrue("Expected H.264 video after pairing, got ${bytes.size} bytes", bytes.size >= 4096)
                val hasSps = (0 until bytes.size - 4).any { i ->
                    bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte() && bytes[i + 2] == 1.toByte() &&
                        (bytes[i + 3].toInt() and 0x1F) == 7
                }
                assertTrue("Stream should contain an H.264 SPS NAL unit", hasSps)
            }
        } finally {
            serverProc.destroy()
            serverProc.waitFor(3, TimeUnit.SECONDS)
            if (serverProc.isAlive) serverProc.destroyForcibly()
            xvfb.destroy()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun linuxHost_listsInstalledSteamGamesAsLaunchableApps() {
        val home = Files.createTempDirectory("homelink_steam_games_").toFile()
        try {
            val main = File(home, ".local/share/Steam/steamapps").apply { mkdirs() }
            val sd = File(home, "sdcard/steamapps").apply { mkdirs() }
            File(main, "libraryfolders.vdf").writeText(
                "\"libraryfolders\"\n{\n \"0\"\n {\n  \"path\"\t\t\"${File(home, ".local/share/Steam").absolutePath}\"\n }\n" +
                    " \"1\"\n {\n  \"path\"\t\t\"${File(home, "sdcard").absolutePath}\"\n }\n}\n"
            )
            fun manifest(dir: File, id: String, name: String) = File(dir, "appmanifest_$id.acf")
                .writeText("\"AppState\"\n{\n\t\"appid\"\t\t\"$id\"\n\t\"name\"\t\t\"$name\"\n}\n")
            manifest(main, "1145360", "Hades")
            manifest(main, "1493710", "Proton Experimental")
            manifest(sd, "620", "Portal 2")

            val pyFile = File(home, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
            val py = "import json, sys; sys.path.insert(0, sys.argv[1]); import homelink_server as s; " +
                "print(json.dumps([[a['id'], a['name'], a['cmd']] for a in s.current_apps()]))"
            val pb = ProcessBuilder("python3", "-c", py, home.absolutePath).redirectErrorStream(true)
            pb.environment()["HOME"] = home.absolutePath
            pb.environment()["HOMELINK_DATA_DIR"] = File(home, "data").absolutePath
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            assertEquals("python failed: $out", 0, proc.waitFor())
            val apps = org.json.JSONArray(out.lines().last())
            val ids = (0 until apps.length()).map { apps.getJSONArray(it).getString(0) }
            assertEquals(
                listOf("steam_big_picture", "desktop", "steam_client", "game_1145360", "game_620"),
                ids
            )
            val hades = apps.getJSONArray(3)
            assertEquals("Hades", hades.getString(1))
            assertEquals("steam://rungameid/1145360", hades.getJSONArray(2).getString(1))
            assertFalse("Proton is a tool, not a game", ids.contains("game_1493710"))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun linuxHost_remembersPairingAcrossRestartUntilForgotten() = runBlocking {
        val tmpDir = Files.createTempDirectory("homelink_remember_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
        fun startHost(vararg extra: String): Process {
            val pb = ProcessBuilder(listOf("python3", pyFile.absolutePath, "--pin", "8642") + extra)
                .redirectErrorStream(true).redirectOutput(File("/dev/null"))
            pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
            return pb.start()
        }
        val client = HomeLinkHostClient()
        suspend fun waitForStatus(token: String?, cert: String?): com.example.network.LinuxHostStatus? {
            repeat(25) {
                client.fetchStatus("127.0.0.1", sessionToken = token, expectedCertSha256 = cert)?.let { return it }
                Thread.sleep(200)
            }
            return null
        }
        fun stop(p: Process) {
            p.destroy()
            p.waitFor(3, TimeUnit.SECONDS)
            if (p.isAlive) p.destroyForcibly()
            Thread.sleep(300)
        }
        var host = startHost()
        try {
            val status = waitForStatus(null, null)
            assertNotNull(status)
            val pair = client.pairWithPin(
                ipAddress = "127.0.0.1",
                pin = "8642",
                useTls = status!!.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null }
            )
            val session = (pair as PairHostResult.Paired).session
            stop(host)

            val saved = File(tmpDir, "paired_devices.json")
            assertTrue("Pairing should be saved", saved.exists())
            assertEquals("Saved pairings must be private", "rw-------",
                java.nio.file.Files.getPosixFilePermissions(saved.toPath()).let { java.nio.file.attribute.PosixFilePermissions.toString(it) })

            host = startHost()
            val afterRestart = waitForStatus(session.sessionToken, session.certSha256.ifBlank { null })
            assertNotNull(afterRestart)
            assertTrue("Same token must still be paired after a host restart", afterRestart!!.isPaired)
            assertEquals("Certificate must stay the same, so the app's pin still matches", session.certSha256, afterRestart.certSha256)
            stop(host)

            val forget = startHost("--forget-devices")
            forget.waitFor(10, TimeUnit.SECONDS)
            host = startHost()
            val afterForget = waitForStatus(session.sessionToken, session.certSha256.ifBlank { null })
            assertNotNull(afterForget)
            assertFalse("Forgotten device must need a new PIN", afterForget!!.isPaired)
        } finally {
            stop(host)
            tmpDir.deleteRecursively()
        }
    }

    /**
     * The Wi-Fi path: pairs, asks for UDP video, then receives real encrypted video packets while
     * throwing away 5% of them, as bad Wi-Fi would. The parity packets must rebuild most losses and
     * whole frames (with a keyframe and SPS/PPS) must still come out. Needs ffmpeg and Xvfb.
     */
    @Test
    fun liveLinuxHost_udpVideoSurvivesPacketLoss() = runBlocking {
        org.junit.Assume.assumeTrue("needs ffmpeg and Xvfb", commandExists("ffmpeg") && commandExists("Xvfb"))
        val display = ":88"
        val xvfb = ProcessBuilder("Xvfb", display, "-screen", "0", "1280x800x24")
            .redirectErrorStream(true).redirectOutput(File("/dev/null")).start()
        val tmpDir = Files.createTempDirectory("homelink_e2e_udp_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
        val pb = ProcessBuilder("python3", pyFile.absolutePath, "--pin", "1928")
            .redirectErrorStream(true).redirectOutput(File(tmpDir, "host.log"))
        pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
        pb.environment()["DISPLAY"] = display
        pb.environment().remove("WAYLAND_DISPLAY")
        pb.environment()["XDG_SESSION_TYPE"] = "x11"
        val serverProc = pb.start()
        val udp = java.net.DatagramSocket(0).apply { soTimeout = 200; receiveBufferSize = 4 shl 20 }
        // Announce a different port than the one we listen on, like an app behind NAT: video must
        // follow the app's "hello" packets back to the real socket.
        val decoy = java.net.DatagramSocket(0)
        try {
            val client = HomeLinkHostClient()
            var status = client.fetchStatus("127.0.0.1")
            var attempts = 0
            while (status == null && attempts < 25) {
                Thread.sleep(200)
                status = client.fetchStatus("127.0.0.1")
                attempts++
            }
            assertNotNull("HomeLink Linux Host failed to start", status)
            val pair = client.pairWithPin("127.0.0.1", "1928", useTls = status!!.isTlsEnabled,
                expectedCertSha256 = status.certSha256.ifBlank { null })
            val session = (pair as PairHostResult.Paired).session

            val factory = HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
            val tcp = (factory.createSocket() as SSLSocket).apply {
                connect(InetSocketAddress("127.0.0.1", HomeLinkHostClient.DEFAULT_H264_PORT), 2000)
                startHandshake()
                soTimeout = 10000
            }
            tcp.use { sock ->
                val hello = JSONObject().put("w", 1280).put("h", 720).put("fps", 30).put("mbps", 6)
                    .put("token", session.sessionToken).put("transport", "udp").put("udp_port", decoy.localPort)
                    .toString() + "\n"
                sock.getOutputStream().write(hello.toByteArray())
                sock.getOutputStream().flush()
                val line = StringBuilder()
                while (true) {
                    val b = sock.getInputStream().read()
                    if (b == -1 || b == '\n'.code) break
                    line.append(b.toChar())
                }
                val reply = JSONObject(line.toString())
                assertEquals("udp", reply.getString("transport"))
                val videoKey = HomeLinkCrypto.hexToBytes(reply.getString("key"))
                val receiver = com.example.network.UdpVideoReceiver(videoKey)
                val hostPort = reply.getInt("port")
                for (i in 0L until 3L) {
                    val h = com.example.network.UdpVideoReceiver.helloPacket(videoKey, i)
                    udp.send(java.net.DatagramPacket(h, h.size, java.net.InetAddress.getByName("127.0.0.1"), hostPort))
                }
                // A forged hello (wrong key) must not redirect the video
                val forged = com.example.network.UdpVideoReceiver.helloPacket(ByteArray(32), 9)
                decoy.send(java.net.DatagramPacket(forged, forged.size, java.net.InetAddress.getByName("127.0.0.1"), hostPort))
                var frames = 0
                var keyFrames = 0
                var configs = 0
                val assembler = com.example.network.H264FrameAssembler(
                    onConfig = { _, _ -> configs++ },
                    onFrame = { _, isKey -> frames++; if (isKey) keyFrames++ }
                )
                val depacketizer = com.example.network.RtpH264Depacketizer(
                    onNal = { d, l -> assembler.onNalUnit(d, l) },
                    onFrameEnd = { assembler.endFrame() }
                )
                val rnd = kotlin.random.Random(42)
                val buf = ByteArray(2048)
                val packet = java.net.DatagramPacket(buf, buf.size)
                var datagrams = 0
                var dropped = 0
                val deadline = System.currentTimeMillis() + 6000
                var lastReport = System.currentTimeMillis()
                while (System.currentTimeMillis() < deadline) {
                    try {
                        udp.receive(packet)
                        datagrams++
                        if (rnd.nextDouble() < 0.05) {
                            dropped++
                        } else {
                            receiver.onDatagram(packet.data, packet.length, System.currentTimeMillis()).forEach(depacketizer::feed)
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                    }
                    receiver.poll(System.currentTimeMillis()).forEach(depacketizer::feed)
                    if (System.currentTimeMillis() - lastReport > 1000) {
                        lastReport = System.currentTimeMillis()
                        sock.getOutputStream().write("{\"lost\":${receiver.lost},\"recv\":${receiver.received}}\n".toByteArray())
                        sock.getOutputStream().flush()
                    }
                }
                assertEquals("Every packet must pass its authenticity check", 0L, receiver.rejected)
                assertTrue("Expected video packets, got $datagrams", datagrams > 100)
                assertTrue("Some packets should have been dropped by the test", dropped > 0)
                assertTrue("Parity packets should rebuild lost packets (recovered=${receiver.recovered}, dropped=$dropped)",
                    receiver.recovered > 0)
                assertTrue("Decoder must get SPS/PPS", configs >= 1)
                assertTrue("Expected a keyframe", keyFrames >= 1)
                assertTrue("Expected most frames to come through, got $frames", frames >= 60)
                println("UDP test: datagrams=$datagrams dropped=$dropped recovered=${receiver.recovered} lost=${receiver.lost} frames=$frames keyframes=$keyFrames")
            }
        } finally {
            udp.close()
            decoy.close()
            serverProc.destroy()
            serverProc.waitFor(3, TimeUnit.SECONDS)
            if (serverProc.isAlive) serverProc.destroyForcibly()
            xvfb.destroy()
            println(File(tmpDir, "host.log").takeIf { it.exists() }?.readText()?.takeLast(1500))
            tmpDir.deleteRecursively()
        }
    }

    /**
     * The host's real UDP video sender (Python) packs 3,000 fake RTP packets of random sizes; the app's
     * receiver gets them with packets dropped at random. Every group that lost at most one packet must
     * come back byte-for-byte, in order.
     */
    @Test
    fun udpVideoFec_rebuildsSingleLossesExactly() {
        val tmpDir = Files.createTempDirectory("homelink_fec_").toFile()
        try {
            val pyFile = File(tmpDir, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
            val py = """
import os, struct, sys, random
sys.path.insert(0, sys.argv[1])
import homelink_server as s
class Cap:
    def __init__(self): self.out = []
    def sendto(self, pkt, dest): self.out.append(pkt)
random.seed(7)
key = bytes(range(32))
cap = Cap()
snd = s.UdpVideoSender(cap, ('x', 1), key)
orig = []
for i in range(3000):
    n = random.randint(20, 1200)
    rtp = bytes([0x80, 0x60 | (0x80 if random.random() < 0.12 else 0)]) + os.urandom(n)
    marker = bool(rtp[1] & 0x80)
    orig.append(rtp)
    snd.add(rtp, marker)
with open(sys.argv[2], 'wb') as f:
    for p in cap.out: f.write(struct.pack('>H', len(p)) + p)
with open(sys.argv[3], 'wb') as f:
    for p in orig: f.write(struct.pack('>H', len(p)) + p)
""".trimIndent()
            val pkts = File(tmpDir, "pkts.bin")
            val orig = File(tmpDir, "orig.bin")
            val pb = ProcessBuilder("python3", "-c", py, tmpDir.absolutePath, pkts.absolutePath, orig.absolutePath)
                .redirectErrorStream(true)
            pb.environment()["HOMELINK_DATA_DIR"] = File(tmpDir, "data").absolutePath
            val proc = pb.start()
            val log = proc.inputStream.bufferedReader().readText()
            assertEquals("python failed: $log", 0, proc.waitFor())

            fun readFramed(f: File): List<ByteArray> {
                val b = f.readBytes()
                val list = ArrayList<ByteArray>()
                var p = 0
                while (p < b.size) {
                    val n = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)
                    list += b.copyOfRange(p + 2, p + 2 + n)
                    p += 2 + n
                }
                return list
            }
            val packets = readFramed(pkts)
            val originals = readFramed(orig)

            val receiver = com.example.network.UdpVideoReceiver(ByteArray(32) { it.toByte() })
            val rnd = kotlin.random.Random(11)
            val got = ArrayList<ByteArray>()
            var now = 0L
            var dropped = 0
            for (p in packets) {
                now += 1
                if (rnd.nextDouble() < 0.03) { dropped++; continue }
                got += receiver.onDatagram(p, p.size, now)
            }
            got += receiver.poll(now + 1000)
            got += receiver.poll(now + 2000)

            assertEquals(0L, receiver.rejected)
            assertTrue("dropped=$dropped", dropped > 50)
            assertTrue("Most single losses must be rebuilt (recovered=${receiver.recovered})", receiver.recovered > dropped / 3)
            // Everything that came out must be an original packet, in the original order
            var cursor = 0
            for (g in got) {
                while (cursor < originals.size && !originals[cursor].contentEquals(g)) cursor++
                assertTrue("Output packet not found in order", cursor < originals.size)
                cursor++
            }
            val delivered = got.size.toDouble() / originals.size
            assertTrue("Expected >= 99% of packets after repair with 3% loss, got ${"%.3f".format(delivered)}", delivered >= 0.99)
            println("FEC test: packets=${packets.size} dropped=$dropped recovered=${receiver.recovered} lost=${receiver.lost} delivered=${"%.4f".format(delivered)}")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun encryptedUdpPackets_roundTripAndCrossVerifyWithPython() {
        val keyHex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val keyBytes = HomeLinkCrypto.hexToBytes(keyHex)
        val receiver = DatagramSocket(0)
        receiver.soTimeout = 2500
        val forwarder = UdpInputForwarder()
        val tmpDir = Files.createTempDirectory("homelink_udp_crypto_").toFile()

        try {
            val serverPy = File(tmpDir, "homelink_server.py").apply {
                writeText(extractEmbeddedServerPy())
            }

            forwarder.start("127.0.0.1", receiver.localPort, udpKeyHex = keyHex)
            var tries = 0
            while (!forwarder.isActive && tries < 20) {
                Thread.sleep(50)
                tries++
            }
            assertTrue("UdpInputForwarder should be active", forwarder.isActive)
            assertTrue("UdpInputForwarder should be encrypted", forwarder.isEncrypted)

            forwarder.sendMouseRelative(18, -11)

            val buf = ByteArray(1024)
            val pkt = DatagramPacket(buf, buf.size)
            receiver.receive(pkt)
            val wireBytes = pkt.data.copyOfRange(0, pkt.length)

            // Wire bytes MUST start with HL1E magic and NOT expose plaintext JSON
            assertEquals("HL1E", String(wireBytes, 0, 4, Charsets.US_ASCII))
            assertFalse(String(wireBytes, Charsets.ISO_8859_1).contains("mouse_rel"))

            // Kotlin decrypt succeeds & tampered byte fails HMAC
            val decryptedKotlin = HomeLinkCrypto.decryptUdpPacket(wireBytes, keyBytes)
            assertNotNull(decryptedKotlin)
            val obj = JSONObject(String(decryptedKotlin!!, Charsets.UTF_8))
            assertEquals("mouse_rel", obj.getString("t"))
            assertEquals(18, obj.getInt("dx"))
            assertEquals(-11, obj.getInt("dy"))

            val tampered = wireBytes.clone()
            tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()
            assertNull("Tampered UDP packet must fail HMAC verification", HomeLinkCrypto.decryptUdpPacket(tampered, keyBytes))

            // Cross-verify: Python homelink_server.decrypt_udp_packet decrypts Kotlin's exact wire bytes!
            val wireHex = wireBytes.joinToString("") { "%02x".format(it) }
            val pyVerify = """
                import json, sys
                sys.path.insert(0, ${"'${tmpDir.absolutePath}'"})
                import homelink_server as srv
                srv.UDP_KEYS.append(bytes.fromhex('$keyHex'))
                plain = srv.decrypt_udp_packet(bytes.fromhex('$wireHex'))
                assert plain is not None, 'Python decrypt returned None'
                msg = json.loads(plain.decode('utf-8'))
                assert msg['t'] == 'mouse_rel' and msg['dx'] == 18 and msg['dy'] == -11
                print('PY_DECRYPT_OK')
            """.trimIndent()
            val pyProc = ProcessBuilder("python3", "-c", pyVerify).redirectErrorStream(true).start()
            val pyOut = pyProc.inputStream.bufferedReader().readText()
            assertTrue(pyProc.waitFor(10, TimeUnit.SECONDS))
            assertEquals("Python UDP decrypt failed:\n$pyOut", 0, pyProc.exitValue())
            assertTrue(pyOut.contains("PY_DECRYPT_OK"))
        } finally {
            forwarder.stop()
            receiver.close()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun linuxHostInput_rejectsPlaintextInjectionAndReplays() {
        val keyHex = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"
        val keyBytes = HomeLinkCrypto.hexToBytes(keyHex)
        val tmpDir = Files.createTempDirectory("homelink_input_guard_").toFile()
        val probe = DatagramSocket(0)
        val inputPort = probe.localPort
        probe.close()
        try {
            File(tmpDir, "homelink_server.py").writeText(extractEmbeddedServerPy())

            fun sealed(json: String): String =
                HomeLinkCrypto.encryptUdpPacket(json.toByteArray(Charsets.UTF_8), keyBytes)
                    .joinToString("") { "%02x".format(it) }

            val goodKey = sealed("""{"seq":10,"t":"key_tap","k":"a"}""")
            val injectedKey = sealed("""{"seq":11,"t":"key_tap","k":"a exec touch /tmp/pwned"}""")
            val oldSeq = sealed("""{"seq":5,"t":"key_tap","k":"b"}""")
            val goodMouse = sealed("""{"seq":12,"t":"mouse_rel","dx":3,"dy":-4}""")

            val py = """
                import json, socket, sys, threading, time
                sys.path.insert(0, ${"'${tmpDir.absolutePath}'"})
                import homelink_server as srv
                sent = []
                class FakeXdo:
                    def run(self, line):
                        sent.append(line)
                srv.HAS_XDOTOOL = True
                srv.PersistentXdotool = FakeXdo
                srv.UDP_KEYS.append(bytes.fromhex('$keyHex'))
                threading.Thread(target=srv.run_udp_input_server, args=($inputPort,), daemon=True).start()
                time.sleep(0.5)
                s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                def send(b):
                    s.sendto(b, ('127.0.0.1', $inputPort))
                    time.sleep(0.05)
                send(json.dumps({'seq': 99, 't': 'key_tap', 'k': 'a exec touch /tmp/pwned'}).encode())
                send(json.dumps({'seq': 100, 't': 'key_tap', 'k': 'c'}).encode())
                good = bytes.fromhex('$goodKey')
                send(good)
                send(good)
                send(bytes.fromhex('$injectedKey'))
                send(bytes.fromhex('$oldSeq'))
                send(bytes.fromhex('$goodMouse'))
                time.sleep(0.3)
                assert sent == ['key a', 'mousemove_relative -- 3 -4'], sent
                assert srv.safe_key_name('Return') == 'Return'
                assert srv.safe_key_name('Alt+Tab') == 'Alt+Tab'
                assert srv.safe_key_name('a\nexec id') == ''
                assert srv.safe_key_name('a exec id') == ''
                print('INPUT_GUARD_OK')
            """.trimIndent()
            val pb = ProcessBuilder("python3", "-c", py).redirectErrorStream(true)
            pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText()
            assertTrue(proc.waitFor(20, TimeUnit.SECONDS))
            assertEquals("Host input guard failed:\n$out", 0, proc.exitValue())
            assertTrue(out.contains("INPUT_GUARD_OK"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun linuxHostPairing_locksOutAfterRepeatedWrongPins() = runBlocking {
        val tmpDir = Files.createTempDirectory("homelink_pin_lockout_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply { writeText(extractEmbeddedServerPy()) }
        val pb = ProcessBuilder("python3", pyFile.absolutePath, "--pin", "5182").redirectErrorStream(true)
        pb.environment()["HOMELINK_DATA_DIR"] = tmpDir.absolutePath
        val serverProc = pb.start()
        try {
            val client = HomeLinkHostClient()
            var status = client.fetchStatus("127.0.0.1")
            var attempts = 0
            while (status == null && attempts < 25) {
                Thread.sleep(200)
                status = client.fetchStatus("127.0.0.1")
                attempts++
            }
            assertNotNull("HomeLink Linux Host failed to start", status)
            val pinned = status!!.certSha256.ifBlank { null }
            repeat(3) {
                val bad = client.pairWithPin("127.0.0.1", "0000", useTls = true, expectedCertSha256 = pinned)
                assertTrue("Wrong PIN should be rejected, got $bad", bad is PairHostResult.Rejected)
            }
            // Even the right PIN is refused while pairing is locked out
            val locked = client.pairWithPin("127.0.0.1", "5182", useTls = true, expectedCertSha256 = pinned)
            assertTrue("Pairing should be locked after 3 wrong PINs, got $locked", locked is PairHostResult.Rejected)
            assertTrue((locked as PairHostResult.Rejected).message.contains("Too many wrong PINs"))

            // The app never sends a PIN over plain HTTP
            val plain = client.pairWithPin("127.0.0.1", "5182", useTls = false)
            assertTrue("Plain-HTTP pairing must be refused, got $plain", plain is PairHostResult.Error)
        } finally {
            serverProc.destroy()
            serverProc.waitFor(3, TimeUnit.SECONDS)
            if (serverProc.isAlive) serverProc.destroyForcibly()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun hidKeyMapperAndWakeOnLan_mappingsAreAccurate() {
        assertEquals(0x04.toByte(), HidKeyMapper.toHidUsageId(KeyEvent.KEYCODE_A))
        assertEquals(0x1A.toByte(), HidKeyMapper.toHidUsageId(KeyEvent.KEYCODE_W))
        assertEquals(0x28.toByte(), HidKeyMapper.toHidUsageId(KeyEvent.KEYCODE_ENTER))
        assertEquals(0x29.toByte(), HidKeyMapper.toHidUsageId(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(HidKeyMapper.MOD_LEFT_SHIFT, HidKeyMapper.modifierMaskForKey(KeyEvent.KEYCODE_SHIFT_LEFT))
        assertEquals("Return", HidKeyMapper.toXdotoolKeyName(KeyEvent.KEYCODE_ENTER))
        assertTrue(WakeOnLanSender.isValidMac("AA:BB:CC:DD:EE:FF"))
        assertFalse(WakeOnLanSender.isValidMac("not-a-mac"))
    }

    @Test
    fun shadowCastDetectorAndRandomPinGeneration_workAccurately() {
        // GENKI ShadowCast 1 (MacroSilicon MS2109 VID 0x534D)
        val genki1 = ShadowCastDetector.classifyUsbDevice(
            vendorId = 0x534D,
            productId = 0x2109,
            productName = "ShadowCast",
            manufacturerName = "GENKI",
            hasVideoInterface = true
        )
        assertNotNull(genki1)
        assertTrue(genki1!!.isKnownShadowCast)
        assertEquals("ShadowCast", genki1.name)

        // GENKI ShadowCast 2 (VID 0x345F)
        val genki2 = ShadowCastDetector.classifyUsbDevice(
            vendorId = 0x345F,
            productId = 0x2130,
            productName = null,
            manufacturerName = null,
            hasVideoInterface = true
        )
        assertNotNull(genki2)
        assertTrue(genki2!!.isKnownShadowCast)

        // Non-video USB mouse should be ignored
        val usbMouse = ShadowCastDetector.classifyUsbDevice(
            vendorId = 0x046D,
            productId = 0xC52B,
            productName = "USB Receiver",
            manufacturerName = "Logitech",
            hasVideoInterface = false
        )
        assertNull(usbMouse)

        // SecureRandom 4-digit PIN generator always outputs 4 digits in 1000..9999 with variety
        val pins = (1..40).map { HomeLinkCrypto.generateSecureFourDigitPin() }
        pins.forEach { pin ->
            assertEquals(4, pin.length)
            assertTrue(pin.all(Char::isDigit))
            assertTrue(pin.toInt() in 1000..9999)
        }
        assertTrue("Generated PINs should vary randomly", pins.toSet().size > 10)
    }
}
