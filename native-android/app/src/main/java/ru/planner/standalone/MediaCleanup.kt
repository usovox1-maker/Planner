package ru.planner.standalone

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import org.json.JSONObject

internal object MediaCleanup {
    data class Photo(val folder: String, val name: String)
    fun references(db: SupportSQLiteDatabase): Set<Photo> = buildSet {
        db.query("SELECT photo, stepPhotos FROM recipes").use { c ->
            while (c.moveToNext()) {
                c.getString(0).takeIf { it.isNotEmpty() }?.let { add(Photo("recipe_photos", it)) }
                val photos = JSONObject(c.getString(1))
                for (step in photos.keys()) add(Photo("recipe_photos", photos.getString(step)))
            }
        }
        db.query("SELECT poster FROM movies").use { c ->
            while (c.moveToNext()) c.getString(0).takeIf { it.isNotEmpty() }?.let { add(Photo("movie_posters", it)) }
        }
    }
    fun remove(context: Context, photos: Set<Photo>) {
        for ((folder, name) in photos) {
            if (folder in listOf("recipe_photos", "movie_posters") && name.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) {
                File(File(context.filesDir, folder), name).delete()
            }
        }
    }
    suspend fun purge(context: Context, kind: String?, id: String?, cutoff: Long) {
        val room = PlannerDb.get(context)
        val removed = room.withTransaction {
            val db = room.openHelper.writableDatabase
            val before = references(db)
            room.trash().purge(kind, id, cutoff)
            before - references(db)
        }
        remove(context, removed)
    }
}
