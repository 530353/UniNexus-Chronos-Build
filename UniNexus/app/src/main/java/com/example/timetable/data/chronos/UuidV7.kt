package com.example.timetable.data.chronos

import java.security.SecureRandom
import java.util.UUID

/**
 * RFC 9562 UUIDv7 generator (time-ordered, 48-bit Unix ms timestamp + random bits).
 * Used for stable cross-device remote_uuid and Chronos primary keys.
 */
object UuidV7 {
    private val random = SecureRandom()

    fun generate(timestampMs: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)

        // 48-bit big-endian timestamp in milliseconds
        bytes[0] = ((timestampMs shr 40) and 0xFF).toByte()
        bytes[1] = ((timestampMs shr 32) and 0xFF).toByte()
        bytes[2] = ((timestampMs shr 24) and 0xFF).toByte()
        bytes[3] = ((timestampMs shr 16) and 0xFF).toByte()
        bytes[4] = ((timestampMs shr 8) and 0xFF).toByte()
        bytes[5] = (timestampMs and 0xFF).toByte()

        // Version 7 (0111)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
        // Variant RFC 4122 / 9562 (10xx)
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()

        var msb = 0L
        var lsb = 0L
        for (i in 0..7) msb = (msb shl 8) or (bytes[i].toLong() and 0xFF)
        for (i in 8..15) lsb = (lsb shl 8) or (bytes[i].toLong() and 0xFF)
        return UUID(msb, lsb).toString()
    }
}
