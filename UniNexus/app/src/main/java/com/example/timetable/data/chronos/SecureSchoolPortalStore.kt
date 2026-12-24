package com.example.timetable.data.chronos

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SchoolPortalCredentials(
    val username: String = "",
    val password: String = "",
    val portalUrl: String = DEFAULT_PORTAL_URL
) {
    val isConfigured: Boolean get() = username.isNotBlank() && password.isNotBlank()

    companion object {
        const val DEFAULT_PORTAL_URL = "https://content.pjhs.tyc.edu.tw/SCH_UI/"
    }
}

/**
 * Hardware-backed Android Keystore (AES-256-GCM) vault for Pingzhen High School portal credentials.
 * Stored exclusively inside `context.noBackupFilesDir` so it is NEVER included in BackupManager JSON,
 * Android Auto Backup, logs, or cloud sync.
 */
object SecureSchoolPortalStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "chronos_pjhs_portal_aes_key"
    private const val FILE_NAME = "chronos_pjhs_portal.enc"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private fun vaultFile(context: Context): File = File(context.noBackupFilesDir, FILE_NAME)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun save(context: Context, credentials: SchoolPortalCredentials) {
        val payload = JSONObject().apply {
            put("username", credentials.username.trim())
            put("password", credentials.password)
            put("portalUrl", credentials.portalUrl.trim().ifBlank { SchoolPortalCredentials.DEFAULT_PORTAL_URL })
        }.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(payload)

        val envelope = JSONObject().apply {
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ct", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }
        vaultFile(context).writeText(envelope.toString(), Charsets.UTF_8)
    }

    fun load(context: Context): SchoolPortalCredentials {
        val file = vaultFile(context)
        if (!file.exists()) return SchoolPortalCredentials()
        return runCatching {
            val envelope = JSONObject(file.readText(Charsets.UTF_8))
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val ct = Base64.decode(envelope.getString("ct"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
            val obj = JSONObject(plain)
            SchoolPortalCredentials(
                username = obj.optString("username", ""),
                password = obj.optString("password", ""),
                portalUrl = obj.optString("portalUrl", SchoolPortalCredentials.DEFAULT_PORTAL_URL)
                    .ifBlank { SchoolPortalCredentials.DEFAULT_PORTAL_URL }
            )
        }.getOrDefault(SchoolPortalCredentials())
    }

    fun hasCredentials(context: Context): Boolean = load(context).isConfigured

    fun clear(context: Context) {
        runCatching {
            val f = vaultFile(context)
            if (f.exists()) f.delete()
        }
    }
}
