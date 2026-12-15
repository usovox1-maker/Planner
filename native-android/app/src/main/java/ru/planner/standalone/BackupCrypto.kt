package ru.planner.standalone

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Versioned, authenticated envelope. Parameters are fixed per version, not supplied by the file. */
internal object BackupCrypto {
    private val magic = "PLANNER1".toByteArray(Charsets.US_ASCII)
    private const val SALT = 32
    private const val NONCE = 12
    private const val HEADER = 8 + SALT + NONCE
    const val MAX_PLAIN = 24 * 1024 * 1024
    const val MAX_FILE = MAX_PLAIN + HEADER + 16

    private fun key(password: CharArray, salt: ByteArray): ByteArray {
        require(password.size in 8..256)
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        require(plain.size <= MAX_PLAIN)
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        val header = magic + salt + nonce
        val key = key(password, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            header + cipher.doFinal(plain)
        } finally { key.fill(0) }
    }
    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        require(file.size in (HEADER + 16)..MAX_FILE && file.copyOfRange(0, 8).contentEquals(magic))
        val key = key(password, file.copyOfRange(8, 8 + SALT))
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, file.copyOfRange(8 + SALT, HEADER)))
            cipher.updateAAD(file.copyOfRange(0, HEADER))
            cipher.doFinal(file, HEADER, file.size - HEADER)
        } finally { key.fill(0) }
    }
}
