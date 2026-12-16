package ru.planner.standalone

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CycleVaultTest {
    @Test fun encryptedSettingsAndPinChangePreserveRecords() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val security=CycleSecurity(context)
        val vault=CycleVault(context)
        // This instrumentation runs in a disposable emulator installation.
        check(!security.configured)
        val first="829173"
        val second="372915"
        security.setup(first)
        try {
            val options=CycleOptions(29,5,2,true)
            val entry=CycleEntry("2025-04-01","Средняя","Тестовая запись","")
            vault.save(entry)
            vault.saveOptions(options)
            assertEquals(options,vault.options())
            assertEquals(entry,vault.read().single())
            assertTrue(security.changePin(first,second))
            assertTrue(security.verify(second))
            assertEquals(entry,vault.read().single())
            val start=java.time.LocalDate.of(2025,5,1)
            vault.savePeriod(start,5)
            assertEquals(5,vault.read().count{it.date>=start.toString()&&it.bleeding!="Нет"})
            assertEquals(entry,vault.read().first{it.date==entry.date})
            val marked=start.plusDays(2).toString()
            vault.trash(marked,System.currentTimeMillis())
            vault.savePeriod(start,5)
            assertEquals(5,vault.read().count{it.date>=start.toString()&&it.bleeding!="Нет"})
            vault.trash(marked,System.currentTimeMillis())
            vault.purgeAll()
            assertTrue(vault.trashed(System.currentTimeMillis()).isEmpty())
            assertEquals(entry,vault.read().first{it.date==entry.date})
            assertTrue(security.resetPinAndData(second){vault.clearAll()})
            assertFalse(security.configured)
            assertTrue(vault.read().isEmpty())
            assertEquals(CycleOptions(),vault.options())
        } finally {
            if(security.configured){
                if(!security.resetPinAndData(second){vault.clearAll()})security.resetPinAndData(first){vault.clearAll()}
            }
        }
    }
}
