package com.smartfilemaster.pro.network

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Saved network connections. Host/user details are kept in app-private preferences; passwords are
 * encrypted with an AES-256-GCM key that lives in the Android Keystore and never leaves the device.
 * The preferences file is excluded from cloud backup and device transfer.
 */
class NetworkConnectionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<NetworkConnection> {
        val raw = prefs.getString(KEY_CONNECTIONS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val o = array.getJSONObject(index)
                val protocol = runCatching { NetworkProtocol.valueOf(o.getString("protocol")) }.getOrNull() ?: return@mapNotNull null
                NetworkConnection(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    protocol = protocol,
                    host = o.getString("host"),
                    port = o.optInt("port", protocol.defaultPort),
                    share = o.optString("share"),
                    username = o.optString("username"),
                    password = o.optString("password").takeIf { it.isNotEmpty() }?.let { decrypt(it) } ?: "",
                    anonymous = o.optBoolean("anonymous", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(connections: List<NetworkConnection>) {
        val array = JSONArray()
        connections.forEach { c ->
            array.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("protocol", c.protocol.name)
                    .put("host", c.host)
                    .put("port", c.port)
                    .put("share", c.share)
                    .put("username", c.username)
                    .put("password", if (c.anonymous || c.password.isEmpty()) "" else encrypt(c.password))
                    .put("anonymous", c.anonymous)
            )
        }
        prefs.edit().putString(KEY_CONNECTIONS, array.toString()).apply()
    }

    fun upsert(connection: NetworkConnection): List<NetworkConnection> {
        val current = load().toMutableList()
        val index = current.indexOfFirst { it.id == connection.id }
        if (index >= 0) current[index] = connection else current.add(connection)
        save(current)
        return current
    }

    fun delete(id: String): List<NetworkConnection> {
        val current = load().filterNot { it.id == id }
        save(current)
        return current
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    /** Returns null when the value cannot be decrypted (e.g. restored on another device). */
    private fun decrypt(stored: String): String? = runCatching {
        val (ivPart, dataPart) = stored.split(':', limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivPart, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(dataPart, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        const val PREFS_NAME = "sfm_network_connections"
        private const val KEY_CONNECTIONS = "connections"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sfm_network_credentials_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
