package ru.planner.standalone

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Logical snapshot: no WAL, machine-specific keys, PIN hashes or unencrypted temporary backups. */
internal class PlannerBackup(private val context: Context, private val room: PlannerDb = PlannerDb.get(context)) {
    private val tables = listOf("task_series", "tasks", "shopping_lists", "shopping_items", "product_categories",
        "purchase_history", "note_folders", "notes", "recipe_groups", "recipes", "movies", "birthdays")
    private val mediaColumns = mapOf("recipes" to ("photo" to "recipe_photos"), "movies" to ("poster" to "movie_posters"))
    private fun mediaName(name: String): Boolean = name.matches(Regex("[a-zA-Z0-9_-]{1,100}"))
    private fun encodeMedia(dir: String, name: String): String {
        require(mediaName(name))
        val file = File(File(context.filesDir, dir), name)
        require(file.isFile && file.length() <= BackupCrypto.MAX_PLAIN)
        return Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }
    suspend fun export(uri: Uri, password: CharArray, privateAuthorized: Boolean) {
        val root = JSONObject().put("schema", 16)
        val data = JSONObject()
        val media = JSONObject()
        room.withTransaction {
            val sql = room.openHelper.writableDatabase
            var totalMedia = 0
            for (table in tables) {
                val rows = JSONArray()
                sql.query("SELECT * FROM $table").use { cursor ->
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        for (i in 0 until cursor.columnCount) {
                            val name = cursor.getColumnName(i)
                            val value: Any = when (cursor.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                                Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                                else -> error("Unsupported column: $table.$name")
                            }
                            row.put(name, value)
                        }
                        mediaColumns[table]?.let { (column, dir) ->
                            val name = row.getString(column)
                            if (name.isNotEmpty() && !media.has("$dir/$name")) {
                                val encoded = encodeMedia(dir, name)
                                totalMedia += encoded.length
                                require(totalMedia <= BackupCrypto.MAX_PLAIN)
                                media.put("$dir/$name", encoded)
                            }
                        }
                        if (table == "recipes") {
                            val photos = JSONObject(row.getString("stepPhotos"))
                            for (step in photos.keys()) {
                                val name = photos.getString(step)
                                val key = "recipe_photos/$name"
                                if (!media.has(key)) {
                                    val encoded = encodeMedia("recipe_photos", name)
                                    totalMedia += encoded.length
                                    require(totalMedia <= BackupCrypto.MAX_PLAIN)
                                    media.put(key, encoded)
                                }
                            }
                        }
                        rows.put(row)
                    }
                }
                data.put(table, rows)
            }
            val configured = CycleSecurity(context).configured
            require(!configured || privateAuthorized)
            val privateEntries = if (configured) CycleVault(context).backupEntries() else emptyList()
            root.put("cycle", JSONArray().apply { privateEntries.forEach {
                put(JSONObject().put("date", it.date).put("bleeding", it.bleeding).put("symptoms", it.symptoms).put("note", it.note).put("deletedAt", it.deletedAt))
            } })
        }
        root.put("data", data).put("media", media)
        val plain = root.toString().toByteArray(Charsets.UTF_8)
        val encrypted = try { BackupCrypto.encrypt(plain, password) } finally { plain.fill(0) }
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(encrypted) }
    }

    private fun readBounded(uri: Uri): ByteArray {
        val output = ByteArrayOutputStream()
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count == -1) break
                require(output.size() + count <= BackupCrypto.MAX_FILE)
                output.write(chunk, 0, count)
            }
        }
        return output.toByteArray()
    }
    private fun columns(db: SupportSQLiteDatabase, table: String): Map<String, String> =
        db.query("PRAGMA table_info($table)").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(1), c.getString(2)) }
        }

    suspend fun restore(uri: Uri, password: CharArray, merge: Boolean, privateAuthorized: Boolean) {
        val encrypted = readBounded(uri)
        val plain = BackupCrypto.decrypt(encrypted, password)
        val root = try { JSONObject(plain.toString(Charsets.UTF_8)) } finally { plain.fill(0) }
        require(root.getInt("schema") in 15..16)
        val objects = root.getJSONObject("data")
        require(objects.keys().asSequence().toSet() == tables.toSet())
        val media = root.getJSONObject("media")
        val cycle = root.getJSONArray("cycle")
        val privateEntries = (0 until cycle.length()).map {
            val row = cycle.getJSONObject(it)
            val date = LocalDate.parse(row.getString("date")).toString()
            val deleted = row.getLong("deletedAt").also { time -> require(time >= 0) }
            CycleEntry(date, row.getString("bleeding").also { value -> require(value in listOf("Нет", "Слабая", "Средняя", "Обильная")) },
                row.getString("symptoms"), row.getString("note"), deleted)
        }
        require(privateEntries.map { it.date }.distinct().size == privateEntries.size)
        val configured = CycleSecurity(context).configured
        require(!configured || privateAuthorized)
        if (privateEntries.isNotEmpty() && !configured) throw BackupNeedsPin()
        val newFiles = mutableListOf<File>()
        val mapped = mutableMapOf<String, String>()
        var committed = false
        try {
            room.withTransaction {
                val sql = room.openHelper.writableDatabase
                if (!merge) for (table in tables.asReversed()) sql.delete(table, null, null)
                for (table in tables) {
                    val schema = columns(sql, table)
                    val rows = objects.getJSONArray(table)
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        if (table == "recipes" && root.getInt("schema") == 15) row.put("stepPhotos", "{}")
                        require(row.keys().asSequence().toSet() == schema.keys)
                        val values = ContentValues()
                        for ((column, type) in schema) {
                            val value = row.get(column)
                            if (value === JSONObject.NULL) values.putNull(column)
                            else when (type) {
                                "INTEGER" -> { require(value is Int || value is Long); values.put(column, (value as Number).toLong()) }
                                "TEXT" -> { require(value is String); values.put(column, value) }
                                else -> error("Unsupported column")
                            }
                        }
                        fun restoreMedia(dir: String, name: String): String {
                            require(mediaName(name))
                            val key = "$dir/$name"
                            return mapped.getOrPut(key) {
                                val target = File(File(context.filesDir, dir).apply { mkdirs() }, UUID.randomUUID().toString())
                                newFiles.add(target)
                                val bytes = Base64.decode(media.getString(key), Base64.NO_WRAP)
                                target.outputStream().use { stream -> stream.write(bytes); stream.fd.sync() }
                                target.name
                            }
                        }
                        mediaColumns[table]?.let { (column, dir) ->
                            val name = row.getString(column)
                            if (name.isNotEmpty()) values.put(column, restoreMedia(dir, name))
                        }
                        if (table == "recipes") {
                            val photos = JSONObject(row.getString("stepPhotos"))
                            val restored = JSONObject()
                            for (step in photos.keys()) restored.put(step, restoreMedia("recipe_photos", photos.getString(step)))
                            values.put("stepPhotos", restored.toString())
                        }
                        sql.insert(table, if (merge) SQLiteDatabase.CONFLICT_IGNORE else SQLiteDatabase.CONFLICT_ABORT, values)
                    }
                }
                if (configured) CycleVault(context).restoreBackup(privateEntries, merge)
            }
            committed = true
            if (configured) CycleVault(context).removeLegacyAfterCommit()
        } finally {
            if (!committed) newFiles.forEach { it.delete() }
        }
    }
}
internal class BackupNeedsPin : IllegalStateException()
