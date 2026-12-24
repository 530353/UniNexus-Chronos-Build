package com.example.timetable.data.chronos

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ByokAiConfig(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_GEMINI_BASE_URL,
    val model: String = DEFAULT_GEMINI_MODEL
) {
    val isConfigured: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()

    companion object {
        const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai/"
        const val DEFAULT_GEMINI_MODEL = "gemini-2.0-flash"
    }
}

/**
 * Android Keystore (AES-256-GCM) encrypted vault for BYOK AI API credentials (Module 4).
 *
 * Security invariants:
 * - Stored in a dedicated app-private binary file encrypted with an AndroidKeyStore hardware-backed key.
 * - NEVER stored in plain SharedPreferences, DataStore, Logcat, or BackupManager JSON exports.
 */
class SecureAiKeyStore(private val context: Context) {
    private val vaultFile: File get() = File(context.noBackupFilesDir, "chronos_byok_vault.bin")
    private val alias = "chronos_byok_aes256_key"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(alias, null)?.let { return it as SecretKey }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    fun save(config: ByokAiConfig) {
        val payload = org.json.JSONObject().apply {
            put("apiKey", config.apiKey.trim())
            put("baseUrl", config.baseUrl.trim())
            put("model", config.model.trim())
        }.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(payload)

        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        vaultFile.writeBytes(Base64.encode(combined, Base64.NO_WRAP))
    }

    fun load(): ByokAiConfig {
        if (!vaultFile.exists()) return ByokAiConfig()
        return runCatching {
            val combined = Base64.decode(vaultFile.readBytes(), Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val plain = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            val obj = org.json.JSONObject(plain)
            ByokAiConfig(
                apiKey = obj.optString("apiKey", ""),
                baseUrl = obj.optString("baseUrl", ByokAiConfig.DEFAULT_GEMINI_BASE_URL),
                model = obj.optString("model", ByokAiConfig.DEFAULT_GEMINI_MODEL)
            )
        }.getOrDefault(ByokAiConfig())
    }

    fun clear() {
        runCatching { if (vaultFile.exists()) vaultFile.delete() }
    }
}
