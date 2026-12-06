package com.simpleweb.affaldsguidedanmark;

import java.time.*;
import java.util.*;

/** Shared date calculation for scheduling and the next-reminder preview. */
final class CalendarReminderPlan {
    static final class Timing {
        final boolean collectionDay;
        final LocalTime clock;
        Timing(boolean collectionDay, LocalTime clock) {
            this.collectionDay = collectionDay;
            this.clock = clock;
        }
    }

    static final class Reminder {
        final LocalDate pickupDate;
        final ZonedDateTime time;
        final List<String> labels;
        Reminder(LocalDate pickupDate, ZonedDateTime time, List<String> labels) {
            this.pickupDate = pickupDate;
            this.time = time;
            this.labels = labels;
        }
    }

    static Timing timing(String value) {
        if (value != null && (value.startsWith("customBefore:") || value.startsWith("customToday:"))) {
            try {
                return new Timing(value.startsWith("customToday:"), LocalTime.parse(value.substring(value.indexOf(':') + 1)));
            } catch (DateTimeException ignored) { }
        }
        return new Timing("pickupMorning".equals(value),
                LocalTime.of("eveningBefore".equals(value) ? 18 : 9, 0));
    }

    static String encode(boolean collectionDay, LocalTime clock) {
        return (collectionDay ? "customToday:" : "customBefore:") + clock.withSecond(0).withNano(0);
    }

    static List<Reminder> upcoming(List<CalendarApi.Pickup> pickups, Set<String> excluded,
                                   String setting, Instant now, ZoneId zone) {
        Timing timing = timing(setting);
        Map<LocalDate, List<String>> days = new TreeMap<>();
        for (CalendarApi.Pickup pickup : pickups) {
            if (excluded.contains(pickup.label)) continue;
            try {
                LocalDate date = LocalDate.parse(pickup.date);
                List<String> labels = days.computeIfAbsent(date, ignored -> new ArrayList<>());
                if (!labels.contains(pickup.label)) labels.add(pickup.label);
            } catch (DateTimeException ignored) { }
        }
        List<Reminder> result = new ArrayList<>();
        for (Map.Entry<LocalDate, List<String>> entry : days.entrySet()) {
            LocalDate day = timing.collectionDay ? entry.getKey() : entry.getKey().minusDays(1);
            ZonedDateTime time = day.atTime(timing.clock).atZone(zone);
            if (!time.toInstant().isAfter(now)) continue;
            result.add(new Reminder(entry.getKey(), time, entry.getValue()));
            if (result.size() == 25) break;
        }
        return result;
    }
}
