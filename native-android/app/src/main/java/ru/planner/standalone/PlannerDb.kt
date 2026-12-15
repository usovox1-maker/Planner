package ru.planner.standalone

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tasks")
data class Task(@PrimaryKey val id: String, val title: String, val day: String, val completed: Boolean = false)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE day = :day ORDER BY completed, title")
    fun observe(day: String): Flow<List<Task>>
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(task: Task)
    @Query("UPDATE tasks SET completed = :completed WHERE id = :id")
    suspend fun complete(id: String, completed: Boolean)
}
@Database(entities = [Task::class], version = 1, exportSchema = false)
abstract class PlannerDb : RoomDatabase() {
    abstract fun tasks(): TaskDao
    companion object {
        @Volatile private var instance: PlannerDb? = null
        fun get(context: Context): PlannerDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, PlannerDb::class.java, "planner-v1.db").build().also { instance = it }
        }
    }
}
