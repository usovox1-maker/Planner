package ru.planner.app.data

import android.content.Context
import androidx.room.Room

object PlannerDatabaseProvider {
    @Volatile private var instance: PlannerDatabase? = null

    fun get(context: Context): PlannerDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                PlannerDatabase::class.java,
                "planner-native.db"
            ).build().also { instance = it }
        }
}
