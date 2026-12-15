package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
class AppearanceSettingsTest {
    @Test fun defaultOrder() = assertEquals(listOf(0,1,2,3,4), AppearanceSettings.normalize(""))
    @Test fun repairOrder() = assertEquals(listOf(3,1,0,2,4), AppearanceSettings.normalize("3,3,1,99"))
}
