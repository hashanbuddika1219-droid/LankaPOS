package com.lankapos.app.core

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Cryptographic PIN hashing using salted, stretched SHA-256 (10,000 iterations).
 * Plaintext PINs or passwords are NEVER stored in Room, DataStore, or Firestore.
 */
object PinCrypto {
    private const val SALT_BYTES = 16
    private const val ITERATIONS = 10_000
    private val rng = SecureRandom()

    data class HashedPin(val hash: String, val salt: String)

    fun isValidPinFormat(pin: String): Boolean {
        val clean = pin.trim()
        return clean.length in 4..8 && clean.all { it.isDigit() }
    }

    fun hashPin(pin: String, existingSaltBase64: String? = null): HashedPin {
        val clean = pin.trim()
        require(isValidPinFormat(clean)) { "PIN must be 4 to 8 digits." }
        val salt = if (!existingSaltBase64.isNullOrBlank()) {
            decode(existingSaltBase64)
        } else {
            ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        }
        return HashedPin(hash = encode(stretch(clean, salt)), salt = encode(salt))
    }

    fun verifyPin(enteredPin: String, expectedHash: String, saltBase64: String): Boolean {
        if (enteredPin.isBlank() || expectedHash.isBlank() || saltBase64.isBlank()) return false
        return try {
            val actual = stretch(enteredPin.trim(), decode(saltBase64))
            val expected = decode(expectedHash)
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    private fun stretch(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        md.update(pin.toByteArray(Charsets.UTF_8))
        var out = md.digest()
        repeat(ITERATIONS - 1) {
            md.reset()
            md.update(out)
            md.update(salt)
            out = md.digest()
        }
        return out
    }

    private fun encode(bytes: ByteArray): String = try {
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    } catch (_: RuntimeException) {
        java.util.Base64.getEncoder().encodeToString(bytes)
    }

    private fun decode(raw: String): ByteArray = try {
        Base64.decode(raw, Base64.NO_WRAP)
    } catch (_: RuntimeException) {
        java.util.Base64.getDecoder().decode(raw)
    }
}
