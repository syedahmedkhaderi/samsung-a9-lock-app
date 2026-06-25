package com.screenguardian.manager

import android.content.Context
import android.util.Base64
import com.screenguardian.Constants
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Stores and verifies the parent's admin PIN.
 *
 * Uses PBKDF2 with HMAC-SHA256 (100,000 iterations) + per-install random salt.
 * The PIN is never stored in plaintext — only the derived hash and salt are
 * persisted. This makes brute-force attacks against the preferences file
 * computationally expensive even if the file is extracted.
 *
 * Includes rate-limiting: after [Constants.MAX_PIN_ATTEMPTS] failed attempts,
 * further attempts are rejected for [Constants.PIN_LOCKOUT_DURATION_MS].
 */
class AdminPasswordManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(Constants.PREF_NAME_SECURE, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "AdminPasswordManager"
        private const val KEY_HASH = "admin_pin_hash"
        private const val KEY_SALT = "admin_pin_salt"
        private const val KEY_ITERATIONS = "admin_pin_iterations"

        private const val PBKDF2_ITERATIONS = 100_000
        private const val HASH_LENGTH_BITS = 256
        private const val SALT_LENGTH_BYTES = 16
    }

    init {
        // Lazy: don't hash the default PIN on the main thread.
        // setPin will be called on first use from a background coroutine.
    }

    /**
     * Sets a new PIN. Accepts 4-8 digits only.
     * Clears the "is default" flag when a non-default PIN is set.
     * @return true if the PIN was accepted, false if validation failed.
     */
    fun setPin(pin: String): Boolean {
        if (!isValidPin(pin)) return false

        val salt = ByteArray(SALT_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(pin, salt, PBKDF2_ITERATIONS)

        prefs.edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_ITERATIONS, PBKDF2_ITERATIONS)
            .putBoolean(Constants.KEY_PIN_IS_DEFAULT, pin == Constants.DEFAULT_PIN)
            .apply()
        return true
    }

    /**
     * Changes the PIN after verifying the current one.
     * @param currentPin the current PIN to authenticate.
     * @param newPin the new PIN to set (4-8 digits).
     * @return true if the change succeeded, false if auth failed or new PIN invalid.
     */
    fun changePin(currentPin: String, newPin: String): Boolean {
        if (!verify(currentPin)) return false
        return setPin(newPin)
    }

    /**
     * Returns true if the PIN is still the factory default ("1234").
     * The UI should force the parent to change it before relying on lockdown.
     */
    fun isDefaultPin(): Boolean {
        // If no PIN exists yet, it will be the default when created
        return !prefs.contains(KEY_HASH) ||
               prefs.getBoolean(Constants.KEY_PIN_IS_DEFAULT, false)
    }

    /**
     * Verifies a PIN against the stored hash, with rate-limiting.
     * @return true if the PIN is correct and not locked out.
     */
    fun verify(pin: String): Boolean {
        // Reject invalid input shape to prevent DoS with huge strings
        if (!isValidPin(pin)) return false

        // Lazy init: set default PIN if none exists yet
        ensureDefaultPin()

        // Check lockout first
        if (isLockedOut()) {
            return false
        }

        val saltStr = prefs.getString(KEY_SALT, null) ?: return false
        val hashStr = prefs.getString(KEY_HASH, null) ?: return false
        val iterations = prefs.getInt(KEY_ITERATIONS, PBKDF2_ITERATIONS)

        val salt = Base64.decode(saltStr, Base64.NO_WRAP)
        val storedHash = Base64.decode(hashStr, Base64.NO_WRAP)
        val inputHash = hashPin(pin, salt, iterations)

        val correct = constantTimeEquals(storedHash, inputHash)

        if (correct) {
            resetFailedAttempts()
        } else {
            recordFailedAttempt()
        }

        return correct
    }

    /**
     * Returns true if the PIN verification is currently locked out due to
     * too many failed attempts.
     */
    fun isLockedOut(): Boolean {
        val lockoutUntil = prefs.getLong(Constants.KEY_PIN_LOCKOUT_UNTIL, 0L)
        return System.currentTimeMillis() < lockoutUntil
    }

    /**
     * Returns the number of seconds remaining in the current lockout, or 0.
     */
    fun getLockoutRemainingSeconds(): Long {
        val lockoutUntil = prefs.getLong(Constants.KEY_PIN_LOCKOUT_UNTIL, 0L)
        val remaining = lockoutUntil - System.currentTimeMillis()
        return if (remaining > 0) remaining / 1000 else 0
    }

    /**
     * Returns the number of failed attempts in the current lockout window.
     */
    fun getFailedAttempts(): Int {
        return prefs.getInt(Constants.KEY_PIN_FAILED_ATTEMPTS, 0)
    }

    private fun recordFailedAttempt() {
        val attempts = getFailedAttempts() + 1
        prefs.edit()
            .putInt(Constants.KEY_PIN_FAILED_ATTEMPTS, attempts)
            .apply()

        if (attempts >= Constants.MAX_PIN_ATTEMPTS) {
            val lockoutUntil = System.currentTimeMillis() + Constants.PIN_LOCKOUT_DURATION_MS
            prefs.edit()
                .putLong(Constants.KEY_PIN_LOCKOUT_UNTIL, lockoutUntil)
                .putInt(Constants.KEY_PIN_FAILED_ATTEMPTS, 0) // reset after triggering lockout
                .apply()
        }
    }

    private fun resetFailedAttempts() {
        prefs.edit()
            .remove(Constants.KEY_PIN_FAILED_ATTEMPTS)
            .remove(Constants.KEY_PIN_LOCKOUT_UNTIL)
            .apply()
    }

    private fun hashPin(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, HASH_LENGTH_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword() // wipe the PIN from memory ASAP
        }
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var result = 0
        for (i in a.indices) {
            result = result or (a[i].toInt() xor b[i].toInt())
        }
        return result == 0
    }

    private fun isValidPin(pin: String): Boolean {
        // 4-8 digits
        return pin.length in 4..8 && pin.all { it.isDigit() }
    }

    /**
     * Lazily initializes the default PIN if none has been set.
     * This avoids running PBKDF2 on the main thread during construction.
     */
    private fun ensureDefaultPin() {
        if (!prefs.contains(KEY_HASH)) {
            setPin(Constants.DEFAULT_PIN)
            prefs.edit().putBoolean(Constants.KEY_PIN_IS_DEFAULT, true).apply()
        }
    }
}
