package ru.planner.standalone

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.ZipInputStream

/**
 * Imports main and per-step Chester photos from a user-selected ZIP.
 * Entry names are allow-listed; archive paths are never used as filesystem paths.
 */
object ChesterPhotoPack {
    private const val MAX_ENTRIES = 700
    private const val MAX_ENTRY_BYTES = 3L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 50L * 1024 * 1024
    private val photoEntry = Regex("^photos/(chester-[0-9]{3}(?:-step-[0-9]{2})?)\\.jpg$")

    fun extract(
        input: InputStream,
        destination: File,
        validRecipeIds: Set<String>
    ): Set<String> {
        require(validRecipeIds.isNotEmpty()) { "Рецепты Chester ещё не загружены" }
        check(destination.exists() || destination.mkdirs()) { "Не удалось создать папку фотографий" }

        var entryCount = 0
        var totalBytes = 0L
        val imported = linkedSetOf<String>()

        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "В архиве слишком много файлов" }

                if (!entry.isDirectory) {
                    val match = photoEntry.matchEntire(entry.name)
                    val id = match?.groupValues?.getOrNull(1)
                    val recipeId = id?.substringBefore("-step-")
                    if (id != null && recipeId != null && recipeId in validRecipeIds) {
                        require(id !in imported) { "Повтор фото для $id" }
                        val temporary = File(destination, ".$id.part")
                        try {
                            var entryBytes = 0L
                            FileOutputStream(temporary).use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = zip.read(buffer)
                                    if (count < 0) break
                                    entryBytes += count
                                    totalBytes += count
                                    require(entryBytes <= MAX_ENTRY_BYTES) { "Фотография слишком большая" }
                                    require(totalBytes <= MAX_TOTAL_BYTES) { "Архив фотографий слишком большой" }
                                    output.write(buffer, 0, count)
                                }
                            }
                            require(isJpeg(temporary)) { "Файл $id не является JPEG" }
                            val target = File(destination, id)
                            if (target.exists()) check(target.delete()) { "Не удалось заменить $id" }
                            if (!temporary.renameTo(target)) {
                                temporary.copyTo(target, overwrite = true)
                                check(temporary.delete()) { "Не удалось завершить импорт $id" }
                            }
                            imported += id
                        } catch (error: Exception) {
                            temporary.delete()
                            throw error
                        }
                    }
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        require(imported.isNotEmpty()) { "В архиве не найдены фотографии Chester" }
        return imported
    }

    private fun isJpeg(file: File): Boolean = runCatching {
        if (!file.isFile || file.length() < 4) return false
        RandomAccessFile(file, "r").use { image ->
            image.readUnsignedByte() == 0xFF &&
                image.readUnsignedByte() == 0xD8 &&
                run {
                    image.seek(image.length() - 2)
                    image.readUnsignedByte() == 0xFF && image.readUnsignedByte() == 0xD9
                }
        }
    }.getOrDefault(false)
}
