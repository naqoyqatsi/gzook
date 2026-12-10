package org.gzook.child

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class TimelineTest {
    private val yerevan = ZoneId.of("Asia/Yerevan")
    private val everyDay = (1..7).toList()
    private val nights = Window(everyDay, "21:00", "07:00")

    /** 2026-12-07 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0, zone: ZoneId = yerevan): Instant =
        LocalDateTime.of(2026, 12, 6 + day, hour, minute).atZone(zone).toInstant()

    private fun timeline(vararg schedule: Window, override: Override? = null, zone: ZoneId = yerevan) =
        Timeline(Rules("d", 1, schedule.toList(), emptyMap(), override), zone)

    @Test
    fun `a window that passes midnight and the end of the week`() {
        val t = timeline(nights)
        assertEquals(Mode.LOCKED, t.mode(at(7, 22)))
        assertEquals(Mode.LOCKED, t.mode(at(8, 6, 59)))
        assertEquals(Mode.UNLOCKED, t.mode(at(8, 7)))
        assertEquals(at(8, 7), t.nextChange(at(7, 22)))
        assertEquals(at(8, 21), t.nextChange(at(8, 7)))
    }

    @Test
    fun `weekdays name the day a window starts`() {
        val t = timeline(Window(listOf(1), "21:00", "07:00"))
        assertEquals(Mode.UNLOCKED, t.mode(at(1, 6)))
        assertEquals(Mode.LOCKED, t.mode(at(2, 6)))
        assertEquals(at(8, 21), t.nextChange(at(2, 7)))
    }

    @Test
    fun `equal times mean 24 hours`() {
        val t = timeline(Window(listOf(2), "00:00", "00:00"))
        assertEquals(at(2, 0), t.nextChange(at(1, 12)))
        assertEquals(at(3, 0), t.nextChange(at(2, 0)))
    }

    @Test
    fun `always the same mode`() {
        assertNull(timeline().nextChange(at(1, 12)))
        assertNull(timeline(Window(everyDay, "00:00", "00:00")).nextChange(at(1, 12)))
    }

    @Test
    fun `overlapping windows are one stretch`() {
        val t = timeline(Window(listOf(1), "08:00", "12:00"), Window(listOf(1), "11:00", "15:00"))
        assertEquals(at(1, 15), t.nextChange(at(1, 9)))
    }

    @Test
    fun `an override wins until it ends`() {
        val t = timeline(nights, override = Override(Mode.UNLOCKED, at(1, 22, 30).epochSecond))
        assertEquals(Mode.UNLOCKED, t.mode(at(1, 22)))
        assertEquals(at(1, 22, 30), t.nextChange(at(1, 22)))
        assertEquals(Mode.LOCKED, t.mode(at(1, 22, 30)))
    }

    @Test
    fun `the next change is when the mode really changes`() {
        val t = timeline(nights, override = Override(Mode.UNLOCKED, at(1, 13).epochSecond))
        assertEquals(at(1, 21), t.nextChange(at(1, 12)))
    }

    @Test
    fun `a window keeps its local times when the clocks change`() {
        val paris = ZoneId.of("Europe/Paris")
        // The clocks go forward in the night to Sunday, 2026-03-29.
        val evening = LocalDateTime.of(2026, 3, 28, 22, 0).atZone(paris).toInstant()
        val morning = LocalDateTime.of(2026, 3, 29, 7, 0).atZone(paris).toInstant()
        assertEquals(morning, timeline(nights, zone = paris).nextChange(evening))
    }
}
