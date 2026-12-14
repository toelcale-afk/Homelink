package com.example.network

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Receives HomeLink Host's UDP video packets: checks each packet's HMAC-SHA256 tag, decrypts it
 * (SHA-256 counter-mode keystream, same scheme as the encrypted input channel), and repairs
 * losses with the XOR parity packet that ends every FEC group (one lost packet per group can be
 * rebuilt). Hands back the RTP packets in order.
 *
 * Packet: "HLV1" | seq u32 | group u32 | idx u8 | k u8 | flags u8 | 0 u8 | ciphertext | tag(16)
 *  - data packet: idx = position in group; flags bit1 marks the group's last data packet, which
 *    also carries k (the group's data count). Plaintext = u16 length + RTP packet.
 *  - parity packet: flags bit0, idx = k = data count. Plaintext = XOR of the zero-padded data plaintexts.
 */
class UdpVideoReceiver(private val key: ByteArray) {

    private class Group(val firstSeenMs: Long) {
        val data = arrayOfNulls<ByteArray>(MAX_GROUP)
        var k = -1
        var parity: ByteArray? = null
        var count = 0
    }

    private val groups = HashMap<Long, Group>()
    private var nextGroup = -1L
    private val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
    private val sha = MessageDigest.getInstance("SHA-256")

    /** Data packets received (including ones rebuilt), lost for good, and rebuilt from parity. */
    var received = 0L
        private set
    var lost = 0L
        private set
    var recovered = 0L
        private set
    var rejected = 0L
        private set

    fun onDatagram(buf: ByteArray, len: Int, nowMs: Long): List<ByteArray> {
        if (len < HEADER + TAG + 2 || buf[0] != 'H'.code.toByte() || buf[1] != 'L'.code.toByte() ||
            buf[2] != 'V'.code.toByte() || buf[3] != '1'.code.toByte()
        ) {
            rejected++
            return emptyList()
        }
        mac.update(buf, 0, len - TAG)
        val expected = mac.doFinal()
        var diff = 0
        for (i in 0 until TAG) diff = diff or (expected[i].toInt() xor buf[len - TAG + i].toInt())
        if (diff != 0) {
            rejected++
            return emptyList()
        }
        val group = readU32(buf, 8)
        val idx = buf[12].toInt() and 0xFF
        val k = buf[13].toInt() and 0xFF
        val flags = buf[14].toInt() and 0xFF
        val plain = decrypt(buf, len)

        if (nextGroup < 0) nextGroup = group
        if (group < nextGroup || group - nextGroup > 1_000) return poll(nowMs) // late duplicate / stale
        val g = groups.getOrPut(group) { Group(nowMs) }
        if (flags and FLAG_PARITY != 0) {
            g.parity = plain
            g.k = k
        } else if (idx < MAX_GROUP && g.data[idx] == null) {
            g.data[idx] = plain
            g.count++
            if (flags and FLAG_LAST != 0) g.k = k
        }
        return poll(nowMs)
    }

    /** Releases every group that is complete, repairable, or given up on (timeout / later groups done). */
    fun poll(nowMs: Long): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        while (nextGroup >= 0) {
            val g = groups[nextGroup]
            if (g == null) {
                // Whole group missing: skip it once a later group has waited long enough
                val later = groups.entries.filter { it.key > nextGroup }
                if (later.isEmpty() || later.none { nowMs - it.value.firstSeenMs >= GROUP_TIMEOUT_MS || it.key > nextGroup + 2 }) break
                lost++
                nextGroup++
                continue
            }
            val k = g.k
            if (k >= 0 && g.count >= k) {
                for (i in 0 until k) g.data[i]?.let { out += unwrap(it) ?: return@let }
                received += k
                finish()
                continue
            }
            val parity = g.parity
            if (k >= 0 && parity != null && g.count == k - 1) {
                var acc = parity.copyOf()
                for (i in 0 until k) g.data[i]?.let { d -> for (j in d.indices) acc[j] = (acc[j].toInt() xor d[j].toInt()).toByte() }
                val missing = (0 until k).first { g.data[it] == null }
                g.data[missing] = acc
                recovered++
                for (i in 0 until k) g.data[i]?.let { out += unwrap(it) ?: return@let }
                received += k
                finish()
                continue
            }
            val laterReady = groups.keys.any { it > nextGroup + 1 }
            if (nowMs - g.firstSeenMs >= GROUP_TIMEOUT_MS || laterReady) {
                // Give up on this group: pass on what arrived, in order
                val total = if (k >= 0) k else (g.data.indexOfLast { it != null } + 1)
                for (i in 0 until total) g.data[i]?.let { out += unwrap(it) ?: return@let }
                received += g.count
                lost += (total - g.count).coerceAtLeast(1)
                finish()
                continue
            }
            break
        }
        return out
    }

    private fun finish() {
        groups.remove(nextGroup)
        nextGroup++
    }

    private fun unwrap(plain: ByteArray): ByteArray? {
        if (plain.size < 2) return null
        val n = ((plain[0].toInt() and 0xFF) shl 8) or (plain[1].toInt() and 0xFF)
        if (n <= 0 || n > plain.size - 2) return null
        return plain.copyOfRange(2, 2 + n)
    }

    private fun decrypt(buf: ByteArray, len: Int): ByteArray {
        val cipherLen = len - HEADER - TAG
        val out = ByteArray(cipherLen)
        var offset = 0
        var counter = 0
        while (offset < cipherLen) {
            sha.update(key)
            sha.update(buf, 4, 12) // nonce = seq | group | idx | k | flags | 0
            sha.update(byteArrayOf((counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte()))
            val block = sha.digest()
            val take = minOf(32, cipherLen - offset)
            for (i in 0 until take) out[offset + i] = (buf[HEADER + offset + i].toInt() xor block[i].toInt()).toByte()
            offset += take
            counter++
        }
        return out
    }

    private fun readU32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    companion object {
        const val HEADER = 16
        const val TAG = 16
        const val MAX_GROUP = 64
        const val FLAG_PARITY = 1
        const val FLAG_LAST = 2
        /** How long to wait for a damaged group before passing on what arrived. */
        const val GROUP_TIMEOUT_MS = 30L

        /**
         * "Hello" the app sends from its video socket to the host's video port: it opens the return
         * path through NAT (ChromeOS runs Android apps behind one) and proves it came from us.
         * "HLP1" | counter u64 | HMAC-SHA256("HLP1" | counter)[:16]
         */
        fun helloPacket(key: ByteArray, counter: Long): ByteArray {
            val head = ByteArray(12)
            head[0] = 'H'.code.toByte(); head[1] = 'L'.code.toByte(); head[2] = 'P'.code.toByte(); head[3] = '1'.code.toByte()
            for (i in 0 until 8) head[4 + i] = (counter ushr (56 - 8 * i)).toByte()
            val tag = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(head)
            return head + tag.copyOf(16)
        }
    }
}

/**
 * Turns RTP H.264 packets (RFC 6184: single NAL, STAP-A, FU-A) back into Annex-B NAL units with a
 * 4-byte start code, and reports the end of each frame from the RTP marker bit, so a frame can go
 * to the decoder the moment its last packet arrives. A fragmented NAL with a missing piece is dropped.
 */
class RtpH264Depacketizer(
    private val onNal: (data: ByteArray, len: Int) -> Unit,
    private val onFrameEnd: () -> Unit
) {
    private val fu = java.io.ByteArrayOutputStream(256 * 1024)
    private var fuActive = false
    private var lastSeq = -1

    fun feed(rtp: ByteArray) {
        if (rtp.size < 13 || (rtp[0].toInt() and 0xC0) != 0x80) return
        val csrc = rtp[0].toInt() and 0x0F
        var offset = 12 + 4 * csrc
        if (rtp[0].toInt() and 0x10 != 0) { // header extension
            if (rtp.size < offset + 4) return
            offset += 4 + 4 * (((rtp[offset + 2].toInt() and 0xFF) shl 8) or (rtp[offset + 3].toInt() and 0xFF))
        }
        var end = rtp.size
        if (rtp[0].toInt() and 0x20 != 0) end -= rtp[rtp.size - 1].toInt() and 0xFF // padding
        if (offset >= end) return
        val marker = rtp[1].toInt() and 0x80 != 0
        val seq = ((rtp[2].toInt() and 0xFF) shl 8) or (rtp[3].toInt() and 0xFF)
        if (lastSeq >= 0 && seq != ((lastSeq + 1) and 0xFFFF)) {
            fuActive = false // a piece went missing: the NAL being rebuilt is unusable
        }
        lastSeq = seq

        val nalHeader = rtp[offset].toInt() and 0xFF
        when (val type = nalHeader and 0x1F) {
            in 1..23 -> emit(rtp, offset, end - offset)
            24 -> { // STAP-A
                var p = offset + 1
                while (p + 2 <= end) {
                    val size = ((rtp[p].toInt() and 0xFF) shl 8) or (rtp[p + 1].toInt() and 0xFF)
                    p += 2
                    if (size == 0 || p + size > end) break
                    emit(rtp, p, size)
                    p += size
                }
            }
            28 -> { // FU-A
                if (offset + 2 > end) return
                val fuHeader = rtp[offset + 1].toInt() and 0xFF
                val start = fuHeader and 0x80 != 0
                val stop = fuHeader and 0x40 != 0
                if (start) {
                    fu.reset()
                    fu.write(START_CODE)
                    fu.write((nalHeader and 0xE0) or (fuHeader and 0x1F))
                    fuActive = true
                }
                if (fuActive) {
                    fu.write(rtp, offset + 2, end - offset - 2)
                    if (stop) {
                        val nal = fu.toByteArray()
                        onNal(nal, nal.size)
                        fuActive = false
                    }
                }
            }
            else -> Unit
        }
        if (marker) onFrameEnd()
    }

    private fun emit(src: ByteArray, offset: Int, len: Int) {
        val nal = ByteArray(len + 4)
        START_CODE.copyInto(nal)
        System.arraycopy(src, offset, nal, 4, len)
        onNal(nal, nal.size)
    }

    private companion object {
        val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
