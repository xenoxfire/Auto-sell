package com.example.core

import java.net.URI
import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/**
 * Pure Kotlin RFC 6238 TOTP generator (HMAC-SHA1, 6 digits, 30s period).
 * Zero external libraries required.
 *
 * Accepts raw Base32 secrets (with spaces, hyphens, lowercase, optional '=' padding)
 * as well as full `otpauth://totp/...?secret=...` URIs.
 */
object TotpGenerator {
    private const val DEFAULT_PERIOD_SEC = 30
    private const val DEFAULT_DIGITS = 6
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    data class TotpResult(
        val code: String,
        val secondsRemaining: Int,
        val periodSec: Int
    )

    data class ParsedSecret(
        val base32Secret: String,
        val periodSec: Int = DEFAULT_PERIOD_SEC,
        val digits: Int = DEFAULT_DIGITS,
        val algorithm: String = "HmacSHA1"
    )

    fun extractSecret(rawInput: String): ParsedSecret? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val queryParams = parseQuery(uri.rawQuery.orEmpty())
            val rawSecret = queryParams["secret"] ?: return null
            val cleaned = cleanBase32(rawSecret)
            if (cleaned.isEmpty()) return null
            val period = queryParams["period"]?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_PERIOD_SEC
            val digits = queryParams["digits"]?.toIntOrNull()?.takeIf { it in 6..8 } ?: DEFAULT_DIGITS
            val algo = when (queryParams["algorithm"]?.uppercase(Locale.US)) {
                "SHA256" -> "HmacSHA256"
                "SHA512" -> "HmacSHA512"
                else -> "HmacSHA1"
            }
            return ParsedSecret(cleaned, period, digits, algo)
        }

        val cleaned = cleanBase32(trimmed)
        if (cleaned.isEmpty()) return null
        return ParsedSecret(cleaned, DEFAULT_PERIOD_SEC, DEFAULT_DIGITS, "HmacSHA1")
    }

    fun generate(rawSecret: String, nowMs: Long = System.currentTimeMillis()): TotpResult? {
        val parsed = extractSecret(rawSecret) ?: return null
        val keyBytes = decodeBase32(parsed.base32Secret) ?: return null
        if (keyBytes.isEmpty()) return null

        val nowSec = nowMs / 1000L
        val counter = nowSec / parsed.periodSec.toLong()
        val remaining = (parsed.periodSec - (nowSec % parsed.periodSec)).toInt()

        val code = computeHotp(
            key = keyBytes,
            counter = counter,
            digits = parsed.digits,
            algorithm = parsed.algorithm
        ) ?: return null

        return TotpResult(
            code = code,
            secondsRemaining = if (remaining == 0) parsed.periodSec else remaining,
            periodSec = parsed.periodSec
        )
    }

    fun secondsRemaining(nowMs: Long = System.currentTimeMillis(), periodSec: Int = DEFAULT_PERIOD_SEC): Int {
        val nowSec = nowMs / 1000L
        val rem = (periodSec - (nowSec % periodSec)).toInt()
        return if (rem == 0) periodSec else rem
    }

    private fun computeHotp(
        key: ByteArray,
        counter: Long,
        digits: Int,
        algorithm: String
    ): String? {
        return runCatching {
            val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
            val mac = Mac.getInstance(algorithm)
            mac.init(SecretKeySpec(key, algorithm))
            val hash = mac.doFinal(counterBytes)

            val offset = hash[hash.size - 1].toInt() and 0x0F
            val binary =
                ((hash[offset].toInt() and 0x7F) shl 24) or
                    ((hash[offset + 1].toInt() and 0xFF) shl 16) or
                    ((hash[offset + 2].toInt() and 0xFF) shl 8) or
                    (hash[offset + 3].toInt() and 0xFF)

            val modulus = 10.0.pow(digits.toDouble()).toInt()
            val otp = binary % modulus
            otp.toString().padStart(digits, '0')
        }.getOrNull()
    }

    internal fun cleanBase32(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val upper = ch.uppercaseChar()
            when {
                upper == ' ' || upper == '-' || upper == '\n' || upper == '\r' || upper == '\t' || upper == '=' -> continue
                upper in 'A'..'Z' || upper in '2'..'7' -> sb.append(upper)
                else -> Unit
            }
        }
        return sb.toString()
    }

    internal fun decodeBase32(base32: String): ByteArray? {
        if (base32.isEmpty()) return null
        val out = ArrayList<Byte>((base32.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0

        for (ch in base32) {
            val value = BASE32_ALPHABET.indexOf(ch)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).trim().lowercase(Locale.US)
                val value = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                result[key] = value
            }
        }
        return result
    }
}
