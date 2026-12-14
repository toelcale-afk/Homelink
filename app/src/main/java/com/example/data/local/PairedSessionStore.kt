package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.network.PairedHostSession
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Remembers HomeLink Host pairings (session token, input key, pinned certificate) so the app can
 * reconnect without a new PIN. The data is encrypted with an AES-GCM key that lives in the Android
 * Keystore and never leaves it. If the Keystore is unavailable, nothing is saved.
 */
class PairedSessionStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<PairedHostSession> {
        val stored = prefs.getString(KEY_BLOB, null) ?: return emptyList()
        return runCatching {
            val (ivPart, dataPart) = stored.split(":", limit = 2)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivPart, Base64.NO_WRAP)))
            val json = String(cipher.doFinal(Base64.decode(dataPart, Base64.NO_WRAP)), Charsets.UTF_8)
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                PairedHostSession(
                    ipAddress = o.getString("ip"),
                    hostname = o.optString("hostname"),
                    sessionToken = o.getString("token"),
                    udpKeyHex = o.getString("udp_key"),
                    isTlsEnabled = o.optBoolean("tls"),
                    certSha256 = o.optString("cert_sha256")
                )
            }
        }.getOrElse {
            // Unreadable (e.g. the Keystore key was reset): start fresh rather than crash
            prefs.edit().remove(KEY_BLOB).apply()
            emptyList()
        }
    }

    fun save(sessions: Collection<PairedHostSession>) {
        runCatching {
            if (sessions.isEmpty()) {
                prefs.edit().remove(KEY_BLOB).apply()
                return
            }
            val array = JSONArray()
            sessions.forEach { s ->
                array.put(
                    JSONObject()
                        .put("ip", s.ipAddress)
                        .put("hostname", s.hostname)
                        .put("token", s.sessionToken)
                        .put("udp_key", s.udpKeyHex)
                        .put("tls", s.isTlsEnabled)
                        .put("cert_sha256", s.certSha256)
                )
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = cipher.doFinal(array.toString().toByteArray(Charsets.UTF_8))
            val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
            prefs.edit().putString(KEY_BLOB, blob).apply()
        }
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "homelink_paired_hosts"
        const val KEY_BLOB = "sessions"
        const val KEY_ALIAS = "homelink_paired_hosts_key"
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
