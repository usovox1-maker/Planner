package ru.planner.standalone

import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Authenticated streaming format. Each record binds its position, length and archive header. */
internal object BackupArchive {
    val magic = "PLANNER2".toByteArray(Charsets.US_ASCII)
    private const val BLOCK = 64 * 1024
    private const val HEAD = 8 + 32 + 8
    const val MAX_MEDIA_TOTAL = 1024L * 1024 * 1024
    const val MAX_MEDIA_FILE = 20L * 1024 * 1024

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        require(password.size in 8..256)
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    private fun cipher(mode: Int, key: ByteArray, header: ByteArray, index: Int, length: Int): Cipher {
        require(index >= 0 && length in 0..BLOCK)
        val position = ByteBuffer.allocate(4).putInt(index).array()
        val nonce = header.copyOfRange(40, 48) + position
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(header)
            updateAAD(position)
            updateAAD(ByteBuffer.allocate(4).putInt(length).array())
        }
    }
    fun output(stream: OutputStream, password: CharArray): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(32).also(random::nextBytes)
        val header = magic + salt + ByteArray(8).also(random::nextBytes)
        val key = derive(password, salt)
        val out = DataOutputStream(stream)
        try { out.write(header) } catch (e: Exception) { key.fill(0); throw e }
        return object : OutputStream() {
            private val buffer = ByteArray(BLOCK)
            private var count = 0
            private var index = 0
            private var closed = false
            private fun record(length: Int) {
                val encrypted = cipher(Cipher.ENCRYPT_MODE, key, header, index++, length).doFinal(buffer, 0, length)
                out.writeInt(length); out.write(encrypted)
            }
            override fun write(value: Int) { check(!closed); buffer[count++] = value.toByte(); if (count == BLOCK) { record(count); count = 0 } }
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                check(!closed)
                require(offset >= 0 && length >= 0 && offset <= bytes.size - length)
                var pos = offset
                var remaining = length
                while (remaining > 0) {
                    val n = minOf(BLOCK - count, remaining)
                    bytes.copyInto(buffer, count, pos, pos + n)
                    pos += n; count += n; remaining -= n
                    if (count == BLOCK) { record(count); count = 0 }
                }
            }
            override fun flush() { out.flush() }
            override fun close() {
                if (closed) return
                closed = true
                try { if (count > 0) record(count); record(0); out.flush() }
                finally { buffer.fill(0); key.fill(0); out.close() }
            }
        }
    }
    fun input(stream: InputStream, password: CharArray): InputStream {
        val input = DataInputStream(stream)
        val header = ByteArray(HEAD).also(input::readFully)
        require(header.copyOfRange(0, 8).contentEquals(magic))
        val key = derive(password, header.copyOfRange(8, 40))
        return object : InputStream() {
            private var index = 0
            private var buffer = ByteArray(0)
            private var offset = 0
            private var ended = false
            private var total = 0L
            private fun advance(): Boolean {
                if (ended) return false
                if (offset < buffer.size) return true
                buffer.fill(0)
                val length = input.readInt()
                require(length in 0..BLOCK)
                total += length
                require(total <= MAX_MEDIA_TOTAL + 64L * 1024 * 1024)
                val encrypted = ByteArray(length + 16).also(input::readFully)
                buffer = cipher(Cipher.DECRYPT_MODE, key, header, index++, length).doFinal(encrypted)
                offset = 0
                if (length == 0) { require(input.read() == -1); ended = true; return false }
                return true
            }
            override fun read(): Int = if (advance()) buffer[offset++].toInt() and 255 else -1
            override fun read(bytes: ByteArray, start: Int, length: Int): Int {
                require(start >= 0 && length >= 0 && start <= bytes.size - length)
                if (length == 0) return 0
                if (!advance()) return -1
                val n = minOf(length, buffer.size - offset)
                buffer.copyInto(bytes, start, offset, offset + n)
                offset += n
                return n
            }
            override fun close() { buffer.fill(0); key.fill(0); input.close() }
        }
    }
}
