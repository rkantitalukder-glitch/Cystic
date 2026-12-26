package com.example.engine

import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/**
 * Exact RFC 6238 TOTP (HMAC-SHA1, 6 digits, 30s period) port of totp.js.
 */
object TotpHelper {
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun normalizeBase32Secret(secret: String?): String {
        return (secret ?: "")
            .uppercase(Locale.US)
            .replace(Regex("[\\s\\-_]"), "")
            .replace(Regex("=+$"), "")
            .replace(Regex("[^A-Z2-7]"), "")
    }

    fun decodeBase32(secret: String): ByteArray {
        val clean = normalizeBase32Secret(secret)
        if (clean.length < 8) {
            throw IllegalArgumentException("Invalid Base32 2FA secret key")
        }
        val bits = StringBuilder(clean.length * 5)
        for (ch in clean) {
            val idx = BASE32_ALPHABET.indexOf(ch)
            if (idx == -1) {
                throw IllegalArgumentException("Invalid Base32 character: $ch")
            }
            bits.append(idx.toString(2).padStart(5, '0'))
        }
        val outSize = bits.length / 8
        val bytes = ByteArray(outSize)
        for (i in 0 until outSize) {
            bytes[i] = bits.substring(i * 8, i * 8 + 8).toInt(2).toByte()
        }
        return bytes
    }

    fun generateTotpCode(
        secret: String,
        stepSeconds: Int = 30,
        digits: Int = 6,
        timestampMs: Long = System.currentTimeMillis(),
    ): String {
        val keyBytes = decodeBase32(secret)
        val counter = (timestampMs / 1000L) / stepSeconds.toLong()
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()

        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
        val hmac = mac.doFinal(counterBytes)

        val offset = hmac.last().toInt() and 0x0F
        val binary =
            ((hmac[offset].toInt() and 0x7F) shl 24) or
                ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
                ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
                (hmac[offset + 3].toInt() and 0xFF)

        val otp = binary % 10.0.pow(digits.toDouble()).toInt()
        return otp.toString().padStart(digits, '0')
    }

    fun remainingSeconds(
        stepSeconds: Int = 30,
        timestampMs: Long = System.currentTimeMillis(),
    ): Int {
        val elapsed = ((timestampMs / 1000L) % stepSeconds.toLong()).toInt()
        return stepSeconds - elapsed
    }

    fun extractSecretFromText(rawText: String?): String {
        val raw = rawText ?: ""
        if (raw.isEmpty()) return ""

        Regex("otpauth://[^?\\s]+\\?[^\\s\"'<>]*secret=([A-Z2-7]{12,64})", RegexOption.IGNORE_CASE)
            .find(raw)
            ?.groupValues?.getOrNull(1)
            ?.let { return normalizeBase32Secret(it) }

        Regex("(?:^|[^A-Z2-7])((?:[A-Z2-7]{4}[\\s\\-]+){3,15}[A-Z2-7]{2,4})(?=$|[^A-Z2-7])")
            .findAll(raw)
            .map { normalizeBase32Secret(it.groupValues[1]) }
            .filter { it.length in 16..64 }
            .toList()
            .let { list ->
                val best = list.firstOrNull { c -> c.any { it in '2'..'7' } } ?: list.firstOrNull()
                if (!best.isNullOrEmpty()) return best
            }

        Regex("\\b[A-Z2-7]{16,64}\\b")
            .findAll(raw)
            .map { normalizeBase32Secret(it.value) }
            .filter { it.length in 16..64 }
            .toList()
            .let { list ->
                return list.firstOrNull { c -> c.any { it in '2'..'7' } } ?: list.firstOrNull().orEmpty()
            }
    }
}
