package uk.noammm.kav.data

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class SavedTripReminderTimesTest {
    private val t = SavedTripReminderTimes
    private fun at(day: String, time: String) = t.on(LocalDate.parse(day), LocalTime.parse(time))

    @Test fun usesPlannedDepartureAndRejectsPastReminder() {
        val departure = at("2026-12-14", "07:35")
        val reminder = at("2026-12-14", "07:20")
        assertEquals(reminder, t.at(departure, 15))
        assertTrue(t.canSet(departure, 15, reminder - 1))
        assertFalse(t.canSet(departure, 15, reminder))
        assertFalse(t.canSet(departure, 0, reminder - 1))
        assertFalse(t.due(departure, 15, departure))
        assertTrue(t.due(departure, 15, reminder))
    }

    @Test fun anotherDateIsSearchedFromTheTripsOwnTimeOfDay() {
        val trip = at("2026-12-14", "07:35")
        val now = at("2026-12-16", "11:00")
        // Tomorrow: from 07:35, not from midnight, where the planner answers the night's first rides.
        assertEquals(at("2026-12-17", "07:35"), t.searchFrom(LocalDate.parse("2026-12-17"), trip, now))
        // Today, with that time already gone: from now on, never in the past.
        assertEquals(now + 60, t.searchFrom(LocalDate.parse("2026-12-16"), trip, now))
    }

    @Test fun autoPickSelectsASingleChoiceOnly() {
        val now = at("2026-12-14", "07:00")
        val only = at("2026-12-14", "07:35")
        assertEquals(only, t.autoPick(listOf(only), 15, now))
        assertNull(t.autoPick(listOf(only, only + 1800), 15, now))
        assertNull(t.autoPick(listOf(only + 1800, only), 15, now))
        assertNull(t.autoPick(emptyList(), 15, now))
    }

    @Test fun autoPickRejectsDeparturesWhoseReminderTimePassed() {
        val now = at("2026-12-14", "07:22")
        val soon = at("2026-12-14", "07:35") // reminder at 07:20, already past for 15 minutes
        assertNull(t.autoPick(listOf(soon), 15, now))
        assertEquals(soon, t.autoPick(listOf(soon), 10, now)) // still settable with a smaller offset
        assertNull(t.autoPick(listOf(soon), 0, now)) // no valid offset, no pick
        val later = at("2026-12-14", "08:05")
        // Mixed: one settable, one past its reminder time - the one valid departure is picked.
        assertEquals(later, t.autoPick(listOf(soon, later), 15, now))
        assertEquals(later, t.autoPick(listOf(later, soon), 15, now))
    }

    @Test fun sundayToThursdayByDefaultAndNoNextDepartureSubstitution() {
        val thursday = at("2026-12-17", "07:35")
        val sunday = at("2026-12-20", "07:35")
        assertEquals(sunday, t.nextWeekday(thursday, thursday, 15, thursday, t.WEEKDAYS))
        val monday = at("2026-12-21", "07:35")
        assertEquals(monday, t.nextWeekday(thursday, sunday, 15, thursday, t.WEEKDAYS))
        assertFalse(t.matches(at("2026-12-21", "07:36"), monday))
        assertTrue(t.matches(monday + 59, monday))
    }

    @Test fun nextOfTheChosenDays() {
        val days = 1 shl 1 or (1 shl 3) // Monday and Wednesday
        val thursday = at("2026-12-17", "07:35")
        assertEquals(at("2026-12-21", "07:35"), t.nextWeekday(thursday, thursday, 15, thursday, days))
        assertEquals(at("2026-12-23", "07:35"), t.nextWeekday(thursday, at("2026-12-21", "07:35"), 15, thursday, days))
        // Today is one of them, but its reminder time has passed: next week's.
        val monday = at("2026-12-21", "07:35")
        assertEquals(at("2026-12-23", "07:35"), t.nextWeekday(monday, 0, 15, monday - 10 * 60, days))
        assertFalse(t.repeatsOn(LocalDate.parse("2026-12-22"), days))
        assertTrue(t.repeatsOn(LocalDate.parse("2026-12-23"), days))
    }

    @Test fun fridayAndSaturdayChosen() {
        val weekend = 1 shl 5 or (1 shl 6)
        val thursday = at("2026-12-17", "09:00")
        assertTrue(t.repeatsOn(LocalDate.parse("2026-12-18"), weekend))
        assertTrue(t.repeatsOn(LocalDate.parse("2026-12-19"), weekend))
        assertFalse(t.repeatsOn(LocalDate.parse("2026-12-20"), weekend))
        assertFalse(t.repeatsOn(LocalDate.parse("2026-12-18"), t.WEEKDAYS))
        assertEquals(at("2026-12-18", "09:00"), t.nextWeekday(thursday, thursday, 15, thursday, weekend))
        assertEquals(at("2026-12-19", "09:00"), t.nextWeekday(thursday, at("2026-12-18", "09:00"), 15, thursday, weekend))
        // After Saturday, the next Friday.
        assertEquals(at("2026-12-25", "09:00"), t.nextWeekday(thursday, at("2026-12-19", "09:00"), 15, at("2026-12-19", "10:00"), weekend))
        // Every day, Saturday included.
        assertEquals(at("2026-12-20", "09:00"), t.nextWeekday(thursday, at("2026-12-19", "09:00"), 15, thursday, 0x7F))
    }

    @Test fun preservesIsraelWallTimeAcrossDaylightSaving() {
        val thursday = at("2026-03-26", "07:35")
        val sunday = at("2026-03-29", "07:35")
        assertEquals(sunday, t.nextWeekday(thursday, thursday, 15, thursday, t.WEEKDAYS))
        assertEquals(71 * 3600L, sunday - thursday)
    }

    @Test fun nextWeekdayRequiresFutureReminderEvenWhenOffsetCrossesMidnight() {
        val sunday = at("2026-12-20", "00:10")
        val saturday = at("2026-12-19", "23:30")
        assertEquals(at("2026-12-19", "23:25"), t.at(sunday, 45))
        assertEquals(at("2026-12-21", "00:10"), t.nextWeekday(sunday, 0, 45, saturday, t.WEEKDAYS))
    }
}
