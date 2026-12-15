package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
class TrashRetentionTest {
    @Test fun retention() { assertEquals(30L, TrashRetention.remaining(1000,1000)); assertEquals(1L, TrashRetention.remaining(1000,1000+TrashRetention.PERIOD-1)); assertEquals(0L, TrashRetention.remaining(1000,1000+TrashRetention.PERIOD)) }
}
