package ru.planner.standalone.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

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

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE date = :date ORDER BY time IS NULL, time, title")
    fun observeForDate(date: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE date BETWEEN :from AND :to ORDER BY date, time")
    fun observeRange(from: String, to: String): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Query("UPDATE tasks SET completed = :completed, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setCompleted(id: String, completed: Boolean, updatedAt: Long)

    @Query("UPDATE tasks SET date = :newDate, updatedAt = :updatedAt WHERE id = :id AND completed = 0")
    suspend fun moveUncompleted(id: String, newDate: String, updatedAt: Long): Int

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE date = :date ORDER BY checked, title")
    fun observeForDate(date: String): Flow<List<PurchaseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PurchaseEntity)

    @Query("UPDATE purchases SET checked = :checked, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setChecked(id: String, checked: Boolean, updatedAt: Long)

    @Query("DELETE FROM purchases WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipes ORDER BY isFavorite DESC, title COLLATE NOCASE")
    fun observeAll(): Flow<List<RecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(recipe: RecipeEntity)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BirthdayDao {
    @Query("SELECT * FROM birthdays ORDER BY substr(birthDate, 6, 5), name COLLATE NOCASE")
    fun observeAll(): Flow<List<BirthdayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(birthday: BirthdayEntity)

    @Query("DELETE FROM birthdays WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface CycleDao {
    @Query("SELECT * FROM cycle_entries ORDER BY date DESC")
    fun observeAll(): Flow<List<CycleEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: CycleEntryEntity)
}

@Database(
    entities = [TaskEntity::class, PurchaseEntity::class, NoteEntity::class, RecipeEntity::class, BirthdayEntity::class, CycleEntryEntity::class],
    version = 1,
    exportSchema = true
)
abstract class PlannerDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun purchases(): PurchaseDao
    abstract fun notes(): NoteDao
    abstract fun recipes(): RecipeDao
    abstract fun birthdays(): BirthdayDao
    abstract fun cycle(): CycleDao
}
