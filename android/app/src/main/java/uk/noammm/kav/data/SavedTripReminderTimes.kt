package uk.noammm.kav.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal object SavedTripReminderTimes {
    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")
    fun date(epoch: Long): LocalDate = Instant.ofEpochSecond(epoch).atZone(zone).toLocalDate()
    fun time(epoch: Long): LocalTime = Instant.ofEpochSecond(epoch).atZone(zone).toLocalTime().withSecond(0).withNano(0)
    fun on(date: LocalDate, time: LocalTime): Long = date.atTime(time).atZone(zone).toEpochSecond()
    fun repeatsOn(date: LocalDate): Boolean = date.dayOfWeek != DayOfWeek.FRIDAY && date.dayOfWeek != DayOfWeek.SATURDAY
    fun nextWeekday(anchor: Long, after: Long, minutes: Int, now: Long): Long {
        val first = if (after == 0L) date(anchor) else date(after).plusDays(1)
        return generateSequence(maxOf(first, date(now))) { it.plusDays(1) }.filter(::repeatsOn).map {
            on(it, time(anchor))
        }.first { canSet(it, minutes, now) }
    }
    fun matches(planned: Long, anchor: Long): Boolean = planned > 0 && planned / 60 == anchor / 60
    // Where a search of another date starts: the kept trip's own time of day on that date, as a repeating reminder looks
    // for its next departure (nextWeekday), and never in the past. From midnight the planner answers the night's first
    // rides, which a daytime trip is never among.
    fun searchFrom(date: LocalDate, trip: Long, now: Long): Long = maxOf(on(date, time(trip)), now + 60)
    fun at(departure: Long, minutes: Int): Long = departure - minutes * 60L
    fun canSet(departure: Long, minutes: Int, now: Long): Boolean = minutes in 1..1440 && at(departure, minutes) > now
    // The picker's one candidate a reminder can actually be set for becomes the chosen departure on its own;
    // zero or several settable ones stay the rider's to pick. A listed departure whose reminder time has already
    // passed for the active offset is not settable and never auto-picked.
    fun autoPick(choices: List<Long>, minutes: Int, now: Long): Long? = choices.filter { canSet(it, minutes, now) }.singleOrNull()
    fun due(departure: Long, minutes: Int, now: Long): Boolean = now >= at(departure, minutes) && now < departure
    // Whether a saved trip's reminder is on, as its bell shows it: one with a departure to come, and one repeating on
    // weekdays also between its departures, while the next one is still to be found.
    fun on(next: Long, repeat: Boolean): Boolean = next > 0 || repeat
}
