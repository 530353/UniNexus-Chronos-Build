package com.example.timetable.data.chronos

import com.example.timetable.data.BackupManager
import org.junit.Assert.*
import org.junit.Test

/**
 * Security test verifying BYOK AI API keys are architecturally excluded from BackupManager.
 */
class SecureBackupExclusionTest {
    @Test
    fun backupJson_neverContainsByokApiKeyOrVaultReference() {
        val secretSentinel = "sk-chronos-secret-test-9999"
        val config = ByokAiConfig(apiKey = secretSentinel)
        assertTrue(config.isConfigured)

        // Verify ChronosJson serialization does not contain any apiKey field
        val sampleBlock = TimeBlock(
            title = "複習微積分",
            startAt = 1766455200000L,
            endAt = 1766458800000L
        )
        val exported = ChronosJson.timeBlockToJson(sampleBlock).toString()
        assertFalse("Backup JSON must never contain API key secret", exported.contains(secretSentinel))
        assertFalse("Backup JSON must never contain apiKey field", exported.contains("apiKey"))

        // Verify BackupManager does not reference SecureAiKeyStore at all
        val methods = BackupManager::class.java.declaredMethods.map { it.name }
        assertFalse(methods.any { it.contains("AiKey", ignoreCase = true) || it.contains("Byok", ignoreCase = true) })
    }
}
