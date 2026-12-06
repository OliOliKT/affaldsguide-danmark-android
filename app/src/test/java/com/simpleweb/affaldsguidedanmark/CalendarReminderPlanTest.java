package com.simpleweb.affaldsguidedanmark;

import org.junit.Test;
import java.time.*;
import java.util.*;
import static org.junit.Assert.*;

public class CalendarReminderPlanTest {
    private final ZoneId zone = ZoneId.of("Europe/Copenhagen");

    @Test public void existingPresetsKeepTheirOriginalTimes() {
        assertEquals(LocalTime.of(18, 0), CalendarReminderPlan.timing("eveningBefore").clock);
        assertEquals(LocalTime.of(9, 0), CalendarReminderPlan.timing("morningBefore").clock);
        assertFalse(CalendarReminderPlan.timing("morningBefore").collectionDay);
        assertTrue(CalendarReminderPlan.timing("pickupMorning").collectionDay);
    }

    @Test public void customTimeGroupsSameDayAndExcludesDeselectedTypes() {
        List<CalendarApi.Pickup> pickups = Arrays.asList(
                new CalendarApi.Pickup("2026-12-07", "pap", "Pap"),
                new CalendarApi.Pickup("2026-12-07", "plast", "Plast"),
                new CalendarApi.Pickup("2026-12-07", "pap", "Pap"),
                new CalendarApi.Pickup("2026-12-07", "glas", "Glas"));
        List<CalendarReminderPlan.Reminder> plan = CalendarReminderPlan.upcoming(pickups,
                Collections.singleton("Glas"), "customBefore:20:35",
                Instant.parse("2026-12-05T12:00:00Z"), zone);
        assertEquals(1, plan.size());
        assertEquals(LocalDateTime.of(2026, 12, 6, 20, 35), plan.get(0).time.toLocalDateTime());
        assertEquals(Arrays.asList("Pap", "Plast"), plan.get(0).labels);
    }

    @Test public void elapsedReminderIsSkippedAndNextCollectionIsUsed() {
        List<CalendarApi.Pickup> pickups = Arrays.asList(
                new CalendarApi.Pickup("2026-12-07", "pap", "Pap"),
                new CalendarApi.Pickup("2026-12-08", "plast", "Plast"));
        List<CalendarReminderPlan.Reminder> plan = CalendarReminderPlan.upcoming(pickups,
                Collections.emptySet(), "customToday:08:15",
                Instant.parse("2026-12-07T08:00:00Z"), zone);
        assertEquals(1, plan.size());
        assertEquals(LocalDate.of(2026, 12, 8), plan.get(0).pickupDate);
    }

    @Test public void daylightSavingGapUsesNextValidLocalTime() {
        List<CalendarReminderPlan.Reminder> plan = CalendarReminderPlan.upcoming(
                Collections.singletonList(new CalendarApi.Pickup("2027-03-28", "pap", "Pap")),
                Collections.emptySet(), "customToday:02:30",
                Instant.parse("2027-03-27T00:00:00Z"), zone);
        assertEquals(LocalTime.of(3, 30), plan.get(0).time.toLocalTime());
    }

    @Test public void invalidCustomTimeFallsBackAndAllExcludedProducesNoReminder() {
        assertEquals(LocalTime.of(9, 0), CalendarReminderPlan.timing("customToday:99:99").clock);
        assertTrue(CalendarReminderPlan.upcoming(
                Collections.singletonList(new CalendarApi.Pickup("2026-12-07", "pap", "Pap")),
                Collections.singleton("Pap"), "eveningBefore",
                Instant.parse("2026-12-05T00:00:00Z"), zone).isEmpty());
    }
}
