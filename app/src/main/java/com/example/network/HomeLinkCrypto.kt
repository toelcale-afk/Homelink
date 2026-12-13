package com.example.network

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Zero-mess encryption helpers shared with our HomeLink Host for Linux:
 * 1) TLS 1.2/1.3 (AES-GCM) SSLSocketFactory with optional SHA-256 certificate fingerprint pinning
 *    (TOFU during initial PIN pairing, strict SHA-256 pinning after pairing).
 * 2) Low-latency Encrypt-then-MAC UDP packet cipher (SHA-256-CTR + 128-bit HMAC-SHA256)
 *    matching Python's stdlib implementation in homelink_server.py (zero pip deps on SteamOS).
 */
object HomeLinkCrypto {

    private val MAGIC = byteArrayOf('H'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte(), 'E'.code.toByte())
    private const val NONCE_LEN = 12
    private const val TAG_LEN = 16
    private val secureRandom = SecureRandom()

    /**
     * Generates a cryptographically random 4-digit pairing PIN (1000..9999) using SecureRandom.
     */
    fun generateSecureFourDigitPin(): String = (1000 + secureRandom.nextInt(9000)).toString()

    val permissiveHostnameVerifier: HostnameVerifier = HostnameVerifier { _, _ -> true }

    /**
     * Creates an SSLSocketFactory that validates the Linux Host's self-signed TLS certificate.
     * When [expectedSha256Hex] is provided (after PIN pairing), any mismatching certificate is rejected.
     * Captures the observed server cert SHA-256 via [onCertFingerprint].
     */
    fun createPinnedSslSocketFactory(
        expectedSha256Hex: String? = null,
        onCertFingerprint: ((String) -> Unit)? = null
    ): SSLSocketFactory {
        val expected = expectedSha256Hex?.lowercase()?.trim()?.ifBlank { null }
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Linux Host did not present a TLS certificate.")
                val fingerprint = sha256Hex(leaf.encoded)
                onCertFingerprint?.invoke(fingerprint)
                if (expected != null && fingerprint != expected) {
                    throw CertificateException(
                        "TLS certificate fingerprint mismatch! Expected $expected but got $fingerprint."
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustManager), secureRandom)
        return context.socketFactory
    }

    /**
     * Encrypts a UTF-8 JSON UDP input payload using SHA-256-CTR + 16-byte HMAC-SHA256 tag.
     * Wire format: "HL1E" (4B) || nonce (12B) || ciphertext (N) || hmac_tag (16B)
     */
    fun encryptUdpPacket(plaintext: ByteArray, keyBytes: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_LEN).also { secureRandom.nextBytes(it) }
        val ciphertext = xorKeystream(plaintext, keyBytes, nonce)
        val headerAndCipher = ByteArray(MAGIC.size + NONCE_LEN + ciphertext.size)
        System.arraycopy(MAGIC, 0, headerAndCipher, 0, MAGIC.size)
        System.arraycopy(nonce, 0, headerAndCipher, MAGIC.size, NONCE_LEN)
        System.arraycopy(ciphertext, 0, headerAndCipher, MAGIC.size + NONCE_LEN, ciphertext.size)
        val tag = computeTag(keyBytes, headerAndCipher)
        return headerAndCipher + tag
    }

    /**
     * Verifies HMAC-SHA256 and decrypts an "HL1E" UDP packet. Returns null if invalid or tampered.
     */
    fun decryptUdpPacket(packet: ByteArray, keyBytes: ByteArray): ByteArray? {
        val minLen = MAGIC.size + NONCE_LEN + TAG_LEN
        if (packet.size < minLen) return null
        for (i in MAGIC.indices) {
            if (packet[i] != MAGIC[i]) return null
        }
        val bodyLen = packet.size - TAG_LEN
        val headerAndCipher = packet.copyOfRange(0, bodyLen)
        val receivedTag = packet.copyOfRange(bodyLen, packet.size)
        val expectedTag = computeTag(keyBytes, headerAndCipher)
        if (!MessageDigest.isEqual(receivedTag, expectedTag)) return null

        val nonce = packet.copyOfRange(MAGIC.size, MAGIC.size + NONCE_LEN)
        val ciphertext = packet.copyOfRange(MAGIC.size + NONCE_LEN, bodyLen)
        return xorKeystream(ciphertext, keyBytes, nonce)
    }

    private fun xorKeystream(data: ByteArray, keyBytes: ByteArray, nonce: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        val digest = MessageDigest.getInstance("SHA-256")
        val counterBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
        var offset = 0
        var counter = 0
        while (offset < data.size) {
            digest.reset()
            digest.update(keyBytes)
            digest.update(nonce)
            counterBuf.clear()
            counterBuf.putInt(counter++)
            digest.update(counterBuf.array())
            val block = digest.digest()
            val take = minOf(block.size, data.size - offset)
            for (i in 0 until take) {
                out[offset + i] = (data[offset + i].toInt() xor block[i].toInt()).toByte()
            }
            offset += take
        }
        return out
    }

    private fun computeTag(keyBytes: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val full = mac.doFinal(message)
        return full.copyOfRange(0, TAG_LEN)
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Invalid hex string length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
