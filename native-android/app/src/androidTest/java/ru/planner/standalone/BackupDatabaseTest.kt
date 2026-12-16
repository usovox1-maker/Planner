package ru.planner.standalone

import android.net.Uri
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.util.UUID
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupDatabaseTest {
    @Test fun mergeAndReplaceAndBadPassword() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "backup_test_" + UUID.randomUUID()
        val testFiles = File(target.cacheDir, prefix).apply { check(mkdirs()) }
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = testFiles
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = target.getSharedPreferences(prefix + name, mode)
        }
        val db = Room.inMemoryDatabaseBuilder(context, PlannerDb::class.java).build()
        val file = File.createTempFile("planner-test", ".planner", context.cacheDir.apply { mkdirs() })
        val password = "test-only-password".toCharArray()
        val uri = Uri.fromFile(file)
        try {
            val backup = PlannerBackup(context, db)
            val original = Task("test-original", "Original", "2026-12-14", time="10:00",createdAt=123,remindMinutes=15)
            db.tasks().insert(original)
            val originalPhoto = File(File(context.filesDir, "recipe_photos").apply { mkdirs() }, "test-photo")
            originalPhoto.writeBytes(byteArrayOf(1, 2, 3, 4))
            db.recipes().save(Recipe("recipe", null, "Recipe", "Ingredient", "Step", "", "", originalPhoto.name, "", stepPhotos = """{"Step":"test-photo"}"""))
            context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme", "dark").commit()
            db.notes().save(Note("pinned",null,"Pinned","Test",123,pinned=true,position=42))
            db.shopping().addList(ShoppingList("dated","Test list",day="2026-12-20"))
            db.shopping().addItem(ShoppingItem("ingredient","dated","Мука","1","кг","Прочее",recipeSources=encodeRecipeSources(listOf("Пирог","Хлеб"))))
            backup.export(uri, password, false)
            db.tasks().update(original.copy(title = "Local edit"))
            db.tasks().insert(Task("second", "New", "2026-12-14"))
            backup.restore(uri, password, true, false)
            assertEquals(2, db.tasks().allTasks().first().size)
            assertEquals("Local edit", db.tasks().allTasks().first().first { it.id == original.id }.title)
            assertTrue(runCatching { backup.restore(uri, "incorrect-pass".toCharArray(), false, false) }.isFailure)
            assertEquals(2, db.tasks().allTasks().first().size)
            context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme", "light").commit()
            backup.restore(uri, password, false, false)
            assertEquals(listOf(original), db.tasks().allTasks().first())
            assertEquals("2026-12-20",db.shopping().lists().first().single().day)
            assertEquals(listOf("Пирог","Хлеб"),decodeRecipeSources(db.shopping().snapshot("dated").single().recipeSources))
            assertTrue(db.notes().notes().first().single().pinned)
            assertEquals(42L,db.notes().notes().first().single().position)
            assertEquals("dark", context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getString("theme", ""))
            val restored = db.recipes().recipes().first().single()
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), File(File(context.filesDir, "recipe_photos"), restored.photo).readBytes())
            assertEquals(restored.photo, org.json.JSONObject(restored.stepPhotos).getString("Step"))
        } finally { password.fill('\u0000'); file.delete(); db.close(); testFiles.deleteRecursively(); listOf("appearance", "shopping_display", "plan_settings", "reminder_settings", "movie_display", "cycle_security").forEach { target.deleteSharedPreferences(prefix + it) } }
    }
}
