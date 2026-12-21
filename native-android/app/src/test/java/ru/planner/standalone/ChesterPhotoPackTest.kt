package ru.planner.standalone

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChesterPhotoPackTest {
    private fun archive(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private val tinyJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte())

    @Test
    fun importsOnlyAllowListedChesterPhotoNames() {
        val directory = createTempDir(prefix = "chester-pack-")
        try {
            val bytes = archive(
                "photos/chester-001.jpg" to tinyJpeg,
                "photos/chester-002.jpg" to tinyJpeg,
                "photos/chester-001-step-01.jpg" to tinyJpeg,
                "photos/chester-999.jpg" to tinyJpeg,
                "photos/../outside.jpg" to tinyJpeg
            )
            val imported = ChesterPhotoPack.extract(
                ByteArrayInputStream(bytes),
                directory,
                setOf("chester-001", "chester-002")
            )
            assertEquals(setOf("chester-001", "chester-002", "chester-001-step-01"), imported)
            assertTrue(File(directory, "chester-001").isFile)
            assertTrue(File(directory, "chester-002").isFile)
            assertTrue(File(directory, "chester-001-step-01").isFile)
            assertFalse(File(directory.parentFile, "outside.jpg").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonJpegContent() {
        val directory = createTempDir(prefix = "chester-pack-invalid-")
        try {
            val bytes = archive("photos/chester-001.jpg" to byteArrayOf(1, 2, 3, 4))
            ChesterPhotoPack.extract(ByteArrayInputStream(bytes), directory, setOf("chester-001"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
