package ru.planner.standalone

import android.net.Uri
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
        val context = InstrumentationRegistry.getInstrumentation().context
        val db = Room.inMemoryDatabaseBuilder(context, PlannerDb::class.java).build()
        val file = File.createTempFile("planner-test", ".planner", context.cacheDir)
        val password = "test-only-password".toCharArray()
        val uri = Uri.fromFile(file)
        try {
            val backup = PlannerBackup(context, db)
            val original = Task("test-original", "Original", "2026-12-14")
            db.tasks().insert(original)
            backup.export(uri, password, false)
            db.tasks().update(original.copy(title = "Local edit"))
            db.tasks().insert(Task("second", "New", "2026-12-14"))
            backup.restore(uri, password, true, false)
            assertEquals(2, db.tasks().allTasks().first().size)
            assertEquals("Local edit", db.tasks().allTasks().first().first { it.id == original.id }.title)
            assertTrue(runCatching { backup.restore(uri, "incorrect-pass".toCharArray(), false, false) }.isFailure)
            assertEquals(2, db.tasks().allTasks().first().size)
            backup.restore(uri, password, false, false)
            assertEquals(listOf(original), db.tasks().allTasks().first())
        } finally { password.fill('\u0000'); file.delete(); db.close() }
    }
}
