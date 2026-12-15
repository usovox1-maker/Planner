package ru.planner.standalone

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class BackupArchiveTest {
    private val password = "archive-test-password".toCharArray()
    @Test fun multipleAuthenticatedBlocksRoundTrip() {
        val source = ByteArray(180_000) { (it * 17).toByte() }
        val bytes = ByteArrayOutputStream().also { target -> BackupArchive.output(target, password).use { it.write(source) } }.toByteArray()
        val recovered = BackupArchive.input(ByteArrayInputStream(bytes), password).use { it.readBytes() }
        assertArrayEquals(source, recovered)
    }
    @Test fun tamperingTruncationAndWrongPasswordFail() {
        val original = ByteArrayOutputStream().also { target -> BackupArchive.output(target, password).use { it.write(ByteArray(100_000)) } }.toByteArray()
        fun rejected(bytes: ByteArray, key: CharArray = password) = runCatching {
            BackupArchive.input(ByteArrayInputStream(bytes), key).use { it.readBytes() }
        }.isFailure
        assertTrue(rejected(original.clone().apply { this[100] = (this[100].toInt() xor 1).toByte() }))
        assertTrue(rejected(original.copyOf(original.size - 16)))
        assertTrue(rejected(original + byteArrayOf(1)))
        assertTrue(rejected(original, "wrong-backup-password".toCharArray()))
    }
}
