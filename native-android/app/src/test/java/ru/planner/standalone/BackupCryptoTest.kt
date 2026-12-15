package ru.planner.standalone
import org.junit.Assert.*
import org.junit.Test

class BackupCryptoTest {
    private val password = "correct backup password".toCharArray()
    @Test fun roundTripAndUniqueCiphertexts() {
        val original = "План: проверить фотографии".toByteArray()
        val first = BackupCrypto.encrypt(original, password)
        val second = BackupCrypto.encrypt(original, password)
        assertFalse(first.contentEquals(second))
        assertArrayEquals(original, BackupCrypto.decrypt(first, password))
        assertArrayEquals(original, BackupCrypto.decrypt(second, password))
    }
    @Test fun wrongPasswordAndCorruptionRejected() {
        val encrypted = BackupCrypto.encrypt(byteArrayOf(1,2,3), password)
        assertTrue(runCatching { BackupCrypto.decrypt(encrypted, "incorrect password".toCharArray()) }.isFailure)
        val damaged = encrypted.clone().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        assertTrue(runCatching { BackupCrypto.decrypt(damaged, password) }.isFailure)
        assertTrue(runCatching { BackupCrypto.decrypt(encrypted.copyOf(encrypted.size - 1), password) }.isFailure)
    }
}
