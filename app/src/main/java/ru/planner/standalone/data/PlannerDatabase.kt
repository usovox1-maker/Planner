package ru.planner.standalone.data

import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val date: String,
    val time: String? = null,
    val completed: Boolean = false,
    val reminderMinutes: Int? = null,
    val updatedAt: Long
)

@Entity(tableName = "purchases")
data class PurchaseEntity(
    @PrimaryKey val id: String,
    val title: String,
    val date: String,
    val quantity: String? = null,
    val unit: String? = null,
    val checked: Boolean = false,
    val updatedAt: Long
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val updatedAt: Long
)

@Entity(tableName = "recipes")
data class RecipeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val ingredientsJson: String = "[]",
    val stepsJson: String = "[]",
    val photoUri: String? = null,
    val preparationMinutes: Int? = null,
    val servings: Double? = null,
    val isFavorite: Boolean = false,
    val updatedAt: Long
)

@Entity(tableName = "birthdays")
data class BirthdayEntity(
    @PrimaryKey val id: String,
    val name: String,
    val birthDate: String,
    val updatedAt: Long
)

@Entity(tableName = "cycle_entries")
data class CycleEntryEntity(
    @PrimaryKey val date: String,
    val period: Boolean = false,
    val symptomsJson: String = "[]",
    val mood: String? = null,
    val note: String? = null,
    val updatedAt: Long
)

@Database(
    entities = [TaskEntity::class, PurchaseEntity::class, NoteEntity::class, RecipeEntity::class, BirthdayEntity::class, CycleEntryEntity::class],
    version = 1,
    exportSchema = true
)
abstract class PlannerDatabase : RoomDatabase()
