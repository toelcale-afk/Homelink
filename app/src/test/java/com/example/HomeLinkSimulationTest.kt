package com.example

import android.bluetooth.BluetoothManager
import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.InputTransportMode
import com.example.input.BluetoothHidController
import com.example.input.DirectInputRouter
import com.example.network.AnnexBNalParser
import com.example.network.HomeLinkCrypto
import com.example.network.HomeLinkHostClient
import com.example.network.LinuxHostBundleProvider
import com.example.network.PairHostResult
import com.example.network.UdpInputForwarder
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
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
class HomeLinkSimulationTest {

    private fun extractEmbeddedServerPy(): String {
        val script = LinuxHostBundleProvider.LINUX_INSTALLER_SCRIPT
        val startMarker = "cat << 'HOMELINK_PY_EOF' > \"\${INSTALL_DIR}/homelink_server.py\"\n"
        val endMarker = "\nHOMELINK_PY_EOF\n"
        val startIdx = script.indexOf(startMarker)
        val endIdx = script.indexOf(endMarker)
        assertTrue("Missing start marker for homelink_server.py", startIdx >= 0)
        assertTrue("Missing end marker for homelink_server.py", endIdx > startIdx)
        return script.substring(startIdx + startMarker.length, endIdx)
    }

    @Test
    fun full1080p60AnnexBStreamSimulation_parsesFragmentedTcpChunksWithZeroDrops() {
        // Simulate 2 seconds (120 frames @ 60fps) of 1080p H.264 Annex-B bitstreams:
        // Every 30-frame GOP begins with SPS (type 7) + PPS (type 8) + IDR (type 5),
        // followed by 29 P-frames (type 1), mixing 3-byte and 4-byte start codes.
        val rawStream = ByteArrayOutputStream(2_400_000)
        val expectedPayloads = mutableListOf<Pair<Boolean, ByteArray>>()

        fun appendNal(useFourByteStartCode: Boolean, nalHeader: Int, bodySize: Int, seed: Int) {
            if (useFourByteStartCode) {
                rawStream.write(byteArrayOf(0x00, 0x00, 0x00, 0x01))
            } else {
                rawStream.write(byteArrayOf(0x00, 0x00, 0x01))
            }
            val payload = ByteArray(bodySize) { idx ->
                if (idx == 0) nalHeader.toByte()
                else (((idx * 31 + seed) % 250) + 5).toByte() // avoid accidental 0x00 0x00 0x01 emulation
            }
            rawStream.write(payload)
            val nalType = nalHeader and 0x1F
            expectedPayloads.add((nalType == 7 || nalType == 8) to payload)
        }

        for (frame in 0 until 120) {
            if (frame % 30 == 0) {
                appendNal(useFourByteStartCode = true, nalHeader = 0x67, bodySize = 28, seed = frame) // SPS
                appendNal(useFourByteStartCode = false, nalHeader = 0x68, bodySize = 10, seed = frame) // PPS
                appendNal(useFourByteStartCode = true, nalHeader = 0x65, bodySize = 36_000, seed = frame) // 1080p IDR
            } else {
                appendNal(
                    useFourByteStartCode = (frame % 2 == 0),
                    nalHeader = 0x41,
                    bodySize = 14_000,
                    seed = frame
                )
            }
        }

        val bitstream = rawStream.toByteArray()
        val parser = AnnexBNalParser(initialCapacityBytes = 512 * 1024)
        val parsedNals = mutableListOf<Pair<Boolean, ByteArray>>()

        // Split bitstream across pathological unaligned TCP chunk sizes (3B, 19B, 137B, 511B, 11234B)
        val chunkSizes = intArrayOf(3, 19, 137, 511, 11234, 4096)
        var offset = 0
        var chunkIdx = 0

        val startNs = System.nanoTime()
        while (offset < bitstream.size) {
            val len = minOf(chunkSizes[chunkIdx % chunkSizes.size], bitstream.size - offset)
            val slice = bitstream.copyOfRange(offset, offset + len)
            parser.feed(slice, len) { data, nalLen, isCodecConfig ->
                // Every NAL emitted to MediaCodec must start with normalized 4-byte 0x00000001
                assertEquals(0x00.toByte(), data[0])
                assertEquals(0x00.toByte(), data[1])
                assertEquals(0x00.toByte(), data[2])
                assertEquals(0x01.toByte(), data[3])
                parsedNals.add(isCodecConfig to data.copyOfRange(4, nalLen))
            }
            offset += len
            chunkIdx++
        }
        parser.flush { data, nalLen, isCodecConfig ->
            assertEquals(0x01.toByte(), data[3])
            parsedNals.add(isCodecConfig to data.copyOfRange(4, nalLen))
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(128, parsedNals.size) // 4 SPS + 4 PPS + 4 IDR + 116 P-frames
        assertEquals(8, parsedNals.count { it.first }) // 4 SPS + 4 PPS codec configs
        assertEquals(120, parsedNals.count { !it.first }) // 120 decoded video frames
        expectedPayloads.forEachIndexed { idx, expected ->
            assertEquals("CodecConfig mismatch at NAL #$idx", expected.first, parsedNals[idx].first)
            assertTrue("Payload byte mismatch at NAL #$idx", expected.second.contentEquals(parsedNals[idx].second))
        }
        assertTrue("1080p60 Annex-B parser should handle 2s bitstream fast (took ${elapsedMs}ms)", elapsedMs < 1500L)
    }

    @Test
    fun liveEncryptedLinuxHost1080pVideoAndAudioSimulation() = runBlocking {
        val tmpDir = Files.createTempDirectory("homelink_sim_1080p_").toFile()
        val pyFile = File(tmpDir, "homelink_server.py").apply {
            writeText(extractEmbeddedServerPy())
        }

        // 1. Validate Python server 1080p60 FFmpeg zero-scale optimization & 48kHz stereo audio commands
        val cmdInspectCode = """
            import sys
            sys.path.insert(0, '${tmpDir.absolutePath}')
            import homelink_server as srv
            srv.SCREEN_W, srv.SCREEN_H = 1920, 1080
            srv.ENCODER_NAME = 'libx264'
            cmd_native = srv.build_ffmpeg_h264_cmd(1920, 1080, 60, 25)
            joined = ' '.join(cmd_native)
            assert '1920x1080' in joined, f'Missing 1920x1080 capture size: {joined}'
            assert 'scale=' not in joined, f'Native 1080p host should skip scale filter: {joined}'
            assert 'repeat-headers=1' in joined and '-bf 0' in joined, f'Missing low-latency H264 params: {joined}'
            assert '-b:v 25M' in joined, f'Missing 25M bitrate: {joined}'
            audio_cmd = srv.build_audio_pcm_cmd(48000, 2)
            audio_joined = ' '.join(audio_cmd)
            assert '48000' in audio_joined and 's16le' in audio_joined, f'Invalid audio cmd: {audio_joined}'
            print('CMD_1080P_AUDIO_OK')
        """.trimIndent()
        val inspectProc = ProcessBuilder("python3", "-c", cmdInspectCode).redirectErrorStream(true).start()
        val inspectOut = inspectProc.inputStream.bufferedReader().readText()
        assertTrue("Command inspect timed out", inspectProc.waitFor(10, TimeUnit.SECONDS))
        assertEquals("Host 1080p/audio command check failed:\n$inspectOut", 0, inspectProc.exitValue())
        assertTrue(inspectOut.contains("CMD_1080P_AUDIO_OK"))

        // 2. Start live encrypted HomeLink Host server with random PIN 8392
        val pb = ProcessBuilder("python3", pyFile.absolutePath, "--pin", "8392")
            .redirectErrorStream(true)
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
            assertNotNull("Linux Host failed to bind", status)
            val initial = status!!
            assertEquals(HomeLinkHostClient.DEFAULT_AUDIO_PORT, initial.audioPort)
            assertTrue("Status should advertise audio capability", initial.hasAudio)

            val pairResult = client.pairWithPin(
                ipAddress = "127.0.0.1",
                pin = "8392",
                apiPort = initial.apiPort,
                useTls = initial.isTlsEnabled,
                expectedCertSha256 = initial.certSha256.ifBlank { null }
            )
            assertTrue("Expected PairHostResult.Paired, got $pairResult", pairResult is PairHostResult.Paired)
            val session = (pairResult as PairHostResult.Paired).session

            // 3. Unauthorized TLS audio stream attempt MUST be rejected immediately
            val unauthAudio: Socket = if (session.isTlsEnabled) {
                HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
                    .createSocket()
                    .apply { connect(InetSocketAddress("127.0.0.1", initial.audioPort), 2000) }
                    .also { (it as SSLSocket).startHandshake() }
            } else {
                Socket().apply { connect(InetSocketAddress("127.0.0.1", initial.audioPort), 2000) }
            }
            unauthAudio.use { sock ->
                sock.soTimeout = 1500
                val badCfg = JSONObject()
                    .put("rate", 48000)
                    .put("ch", 2)
                    .put("token", "unauthorized-token")
                    .toString() + "\n"
                sock.getOutputStream().write(badCfg.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                val firstByte = sock.getInputStream().read()
                assertEquals("Unauthorized audio client must be closed with EOF", -1, firstByte)
            }

            // 4. Authorized 1080p60 TLS video (:47996) + TLS audio (:47994) handshakes succeed
            val authAudio: Socket = if (session.isTlsEnabled) {
                HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
                    .createSocket()
                    .apply { connect(InetSocketAddress("127.0.0.1", initial.audioPort), 2000) }
                    .also { (it as SSLSocket).startHandshake() }
            } else {
                Socket().apply { connect(InetSocketAddress("127.0.0.1", initial.audioPort), 2000) }
            }
            authAudio.use { sock ->
                assertTrue(sock.isConnected)
                val cfg = JSONObject()
                    .put("rate", 48000)
                    .put("ch", 2)
                    .put("token", session.sessionToken)
                    .toString() + "\n"
                sock.getOutputStream().write(cfg.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
            }

            val authVideo: Socket = if (session.isTlsEnabled) {
                HomeLinkCrypto.createPinnedSslSocketFactory(session.certSha256)
                    .createSocket()
                    .apply { connect(InetSocketAddress("127.0.0.1", initial.h264Port), 2000) }
                    .also { (it as SSLSocket).startHandshake() }
            } else {
                Socket().apply { connect(InetSocketAddress("127.0.0.1", initial.h264Port), 2000) }
            }
            authVideo.use { sock ->
                assertTrue(sock.isConnected)
                val cfg = JSONObject()
                    .put("w", 1920)
                    .put("h", 1080)
                    .put("fps", 60)
                    .put("mbps", 25)
                    .put("token", session.sessionToken)
                    .toString() + "\n"
                sock.getOutputStream().write(cfg.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
            }

            // Host must remain completely healthy after video/audio handshakes
            val postStatus = client.fetchStatus(
                ipAddress = "127.0.0.1",
                sessionToken = session.sessionToken,
                expectedCertSha256 = session.certSha256.ifBlank { null }
            )
            assertNotNull("Host stayed responsive after 1080p video+audio simulation", postStatus)
            assertTrue(postStatus!!.isPaired)
        } finally {
            serverProc.destroy()
            serverProc.waitFor(3, TimeUnit.SECONDS)
            if (serverProc.isAlive) serverProc.destroyForcibly()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun highFrequency120HzInputBurstSimulation_zeroPacketDropsAndExactOrdering() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyHex = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
        val keyBytes = HomeLinkCrypto.hexToBytes(keyHex)
        val receiver = DatagramSocket(0).apply {
            receiveBufferSize = 256 * 1024
            soTimeout = 3000
        }
        val forwarder = UdpInputForwarder()
        val router = DirectInputRouter(
            bluetoothHidController = BluetoothHidController(context),
            udpInputForwarder = forwarder
        ).apply {
            mouseSensitivity = 1.0f
            setTransport(InputTransportMode.DIRECT_CABLE_UDP)
        }

        try {
            router.connectDirectCable("127.0.0.1", receiver.localPort, udpKeyHex = keyHex)
            var tries = 0
            while (!forwarder.isActive && tries < 25) {
                Thread.sleep(40)
                tries++
            }
            assertTrue("UdpInputForwarder must become active", forwarder.isActive)

            // Burst 80 mouse relative deltas + 10 key press/release pairs (100 packets total)
            for (step in 1..80) {
                router.sendRelativeMouse(step.toFloat(), -1f)
            }
            for (k in 1..10) {
                router.sendKey(KeyEvent.KEYCODE_W, pressed = true)
                router.sendKey(KeyEvent.KEYCODE_W, pressed = false)
            }

            val receivedDx = mutableListOf<Int>()
            var receivedKeys = 0
            val buf = ByteArray(1024)
            repeat(100) { idx ->
                val pkt = DatagramPacket(buf, buf.size)
                receiver.receive(pkt)
                val raw = pkt.data.copyOfRange(0, pkt.length)
                assertEquals("Packet #$idx must be HL1E encrypted", "HL1E", String(raw, 0, 4, Charsets.US_ASCII))
                val plain = HomeLinkCrypto.decryptUdpPacket(raw, keyBytes)
                assertNotNull("Packet #$idx failed decryption/HMAC", plain)
                val obj = JSONObject(String(plain!!, Charsets.UTF_8))
                when (obj.getString("t")) {
                    "mouse_rel" -> receivedDx.add(obj.getInt("dx"))
                    "key" -> receivedKeys++
                }
            }

            assertEquals("Zero mouse packets dropped", 80, receivedDx.size)
            assertEquals("Zero keyboard packets dropped", 20, receivedKeys)
            assertEquals(
                "Channel-ordered sender must preserve strict 1..80 mouse burst order",
                (1..80).toList(),
                receivedDx
            )
            assertFalse(receivedDx.isEmpty())
        } finally {
            router.release()
            receiver.close()
        }
    }
}
