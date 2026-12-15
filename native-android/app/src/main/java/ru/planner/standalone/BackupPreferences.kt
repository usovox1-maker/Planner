package ru.planner.standalone

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/** Portable application preferences only. Credentials, biometric switches and notification delivery IDs stay device-local. */
internal object BackupPreferences {
    private val keys = mapOf(
        "appearance" to mapOf("theme" to "text", "scale" to "int", "order" to "text", "hidden" to "set"),
        "shopping_display" to mapOf("grouped" to "boolean", "order" to "text"),
        "plan_settings" to mapOf("auto_move_overdue" to "boolean", "view_mode" to "text", "sort" to "text"),
        "movie_display" to mapOf("layout" to "text", "sort" to "text", "genres" to "text"),
        "reminder_settings" to mapOf("birthday_time" to "text", "birthday_lead" to "int")
    )
    fun snapshot(context: Context) = JSONObject().apply {
        for ((name, allowed) in keys) {
            val values = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            put(name, JSONObject().apply {
                for (key in allowed.keys) {
                    val value = values[key] ?: continue
                    put(key, if (value is Set<*>) JSONArray(value.toList()) else value)
                }
            })
        }
    }
    fun validate(source: JSONObject) {
        require(source.keys().asSequence().toSet().all { it in keys } && (keys.keys - "movie_display").all { source.has(it) })
        for ((name, allowed) in keys) {
            val objectValues = if (source.has(name)) source.getJSONObject(name) else JSONObject()
            for (key in objectValues.keys()) {
                val value = objectValues.get(key)
                when (allowed[key]) {
                    "text" -> require(value is String && value.length <= 100_000)
                    "int" -> require(value is Int)
                    "boolean" -> require(value is Boolean)
                    "set" -> {
                        require(value is JSONArray && value.length() <= 20)
                        for (i in 0 until value.length()) require(value.get(i) is String)
                    }
                    else -> error("Unknown preference")
                }
            }
        }
    }
    fun schedule(db: SupportSQLiteDatabase, source: JSONObject) {
        validate(source)
        db.execSQL("INSERT OR REPLACE INTO pending_restore_preferences (id, json) VALUES (1, ?)", arrayOf(source.toString()))
    }
    // A pending record survives process death: retry until all preferences are committed.
    suspend fun applyPending(context: Context, room: PlannerDb = PlannerDb.get(context)): Unit = room.withTransaction {
        val db = room.openHelper.writableDatabase
        val pending = db.query("SELECT json FROM pending_restore_preferences WHERE id = 1").use { if (it.moveToFirst()) it.getString(0) else null }
        if (pending != null) {
            val source = JSONObject(pending)
            validate(source)
            for ((name, allowed) in keys) {
                val values = if (source.has(name)) source.getJSONObject(name) else JSONObject()
                val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
                for (key in values.keys()) when (allowed[key]) {
                    "text" -> edit.putString(key, values.getString(key))
                    "int" -> edit.putInt(key, values.getInt(key))
                    "boolean" -> edit.putBoolean(key, values.getBoolean(key))
                    "set" -> {
                        val array = values.getJSONArray(key)
                        edit.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
                    }
                }
                check(edit.commit())
            }
            db.execSQL("DELETE FROM pending_restore_preferences WHERE id = 1")
        }
        Unit
    }
}
