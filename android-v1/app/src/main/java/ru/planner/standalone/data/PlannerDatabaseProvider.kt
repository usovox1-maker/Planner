package ru.planner.standalone.data

import android.content.Context
import androidx.room.Room

class PlannerDatabaseProvider(context: Context) {
    val database: PlannerDatabase = Room.databaseBuilder(
        context.applicationContext,
        PlannerDatabase::class.java,
        PlannerDatabase.DATABASE_NAME
    ).build()
}
