package ru.planner.standalone.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tasks", indices = [Index("date")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val date: String,
    val time: String? = null,
    val completed: Boolean = false,
    val reminderMinutes: Int? = null,
    val repeatRuleJson: String? = null,
    val priority: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "purchases", indices = [Index("date"), Index("checked")])
data class PurchaseEntity(
    @PrimaryKey val id: String,
    val date: String,
    val title: String,
    val quantityText: String? = null,
    val unitText: String? = null,
    val checked: Boolean = false,
    val category: String? = null,
    val createdAt: Long
)

@Entity(tableName = "notes", indices = [Index("updatedAt")])
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "recipes", indices = [Index("title"), Index("isFavorite")])
data class RecipeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val groupsJson: String = "[]",
    val preparationMinutes: Int? = null,
    val servings: Double? = null,
    val sourceUrl: String? = null,
    val photoUri: String? = null,
    val isFavorite: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "recipe_ingredients",
    foreignKeys = [ForeignKey(
        entity = RecipeEntity::class,
        parentColumns = ["id"],
        childColumns = ["recipeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("recipeId"), Index(value = ["recipeId", "sortOrder"])]
)
data class RecipeIngredientEntity(
    @PrimaryKey val id: String,
    val recipeId: String,
    val name: String,
    val originalAmount: String = "",
    val baseQuantity: Double? = null,
    val unit: String? = null,
    val sortOrder: Int
)

@Entity(
    tableName = "recipe_steps",
    foreignKeys = [ForeignKey(
        entity = RecipeEntity::class,
        parentColumns = ["id"],
        childColumns = ["recipeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["recipeId", "sortOrder"])]
)
data class RecipeStepEntity(
    @PrimaryKey val id: String,
    val recipeId: String,
    val instruction: String,
    val sortOrder: Int
)

@Entity(tableName = "movies", indices = [Index("title"), Index("status")])
data class MovieEntity(
    @PrimaryKey val id: String,
    val title: String,
    val releaseYear: Int? = null,
    val mediaType: String = "movie",
    val status: String = "planned",
    val posterUri: String? = null,
    val personalRating: Int? = null,
    val createdAt: Long
)

@Entity(tableName = "birthdays", indices = [Index("birthDate")])
data class BirthdayEntity(
    @PrimaryKey val id: String,
    val name: String,
    val birthDate: String,
    val remindDayBefore: Boolean = true,
    val remindOnDay: Boolean = true
)

@Entity(tableName = "cycle_days")
data class CycleDayEntity(
    @PrimaryKey val date: String,
    val isPeriod: Boolean = false,
    val flow: String? = null,
    val symptomsJson: String = "[]",
    val mood: String? = null,
    val note: String = ""
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY date, time, createdAt")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE date = :date ORDER BY time, createdAt")
    fun observeForDate(date: String): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(task: TaskEntity)

    @Update
    suspend fun update(task: TaskEntity)

    @Query("UPDATE tasks SET date = :newDate, updatedAt = :updatedAt WHERE id = :id AND completed = 0")
    suspend fun moveUncompleted(id: String, newDate: String, updatedAt: Long): Int

    @Delete
    suspend fun delete(task: TaskEntity)
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE date = :date ORDER BY checked, category, title")
    fun observeForDate(date: String): Flow<List<PurchaseEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(purchase: PurchaseEntity)

    @Update
    suspend fun update(purchase: PurchaseEntity)

    @Delete
    suspend fun delete(purchase: PurchaseEntity)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: NoteEntity)

    @Update
    suspend fun update(note: NoteEntity)

    @Delete
    suspend fun delete(note: NoteEntity)
}

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipes ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE")
    fun observeFavorites(): Flow<List<RecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(recipe: RecipeEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertIngredients(items: List<RecipeIngredientEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSteps(items: List<RecipeStepEntity>)

    @Transaction
    suspend fun saveRecipe(
        recipe: RecipeEntity,
        ingredients: List<RecipeIngredientEntity>,
        steps: List<RecipeStepEntity>
    ) {
        insert(recipe)
        if (ingredients.isNotEmpty()) insertIngredients(ingredients)
        if (steps.isNotEmpty()) insertSteps(steps)
    }

    @Query("SELECT * FROM recipe_ingredients WHERE recipeId = :recipeId ORDER BY sortOrder")
    suspend fun ingredients(recipeId: String): List<RecipeIngredientEntity>

    @Query("SELECT * FROM recipe_steps WHERE recipeId = :recipeId ORDER BY sortOrder")
    suspend fun steps(recipeId: String): List<RecipeStepEntity>

    @Update
    suspend fun update(recipe: RecipeEntity)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: String)
}

@Dao
interface MovieDao {
    @Query("SELECT * FROM movies ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MovieEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(movie: MovieEntity)

    @Update
    suspend fun update(movie: MovieEntity)

    @Delete
    suspend fun delete(movie: MovieEntity)
}

@Dao
interface BirthdayDao {
    @Query("SELECT * FROM birthdays ORDER BY substr(birthDate, 6, 5), name COLLATE NOCASE")
    fun observeAll(): Flow<List<BirthdayEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(birthday: BirthdayEntity)

    @Update
    suspend fun update(birthday: BirthdayEntity)

    @Delete
    suspend fun delete(birthday: BirthdayEntity)
}

@Dao
interface CycleDao {
    @Query("SELECT * FROM cycle_days ORDER BY date DESC")
    fun observeAll(): Flow<List<CycleDayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(day: CycleDayEntity)

    @Query("DELETE FROM cycle_days WHERE date = :date")
    suspend fun delete(date: String)
}

@Database(
    entities = [
        TaskEntity::class,
        PurchaseEntity::class,
        NoteEntity::class,
        RecipeEntity::class,
        RecipeIngredientEntity::class,
        RecipeStepEntity::class,
        MovieEntity::class,
        BirthdayEntity::class,
        CycleDayEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class PlannerDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun purchases(): PurchaseDao
    abstract fun notes(): NoteDao
    abstract fun recipes(): RecipeDao
    abstract fun movies(): MovieDao
    abstract fun birthdays(): BirthdayDao
    abstract fun cycle(): CycleDao

    companion object {
        const val DATABASE_NAME = "planner.db"
    }
}
