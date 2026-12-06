package com.simpleweb.affaldsguidedanmark;

import androidx.annotation.Keep;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Matches only documented municipality and collection-label combinations. */
final class CalendarPreparation {
    @Keep static final class Rule {
        String municipality;
        List<String> labels;
        Map<String, String> guidance;
        String sourceURL;
        String checkedDate;
    }

    static final class Match {
        final CalendarApi.Pickup pickup;
        final Rule rule;
        Match(CalendarApi.Pickup pickup, Rule rule) {
            this.pickup = pickup;
            this.rule = rule;
        }
    }

    static Match next(List<Rule> rules, String municipality, List<CalendarApi.Pickup> pickups, LocalDate today) {
        Match result = null;
        for (CalendarApi.Pickup pickup : pickups) {
            if (!today.toString().equals(pickup.date) && !today.plusDays(1).toString().equals(pickup.date)) continue;
            for (Rule rule : rules) {
                if (!normalize(rule.municipality).equals(normalize(municipality))
                        || rule.sourceURL == null || !rule.sourceURL.startsWith("https://")
                        || rule.labels == null || pickup.label == null) continue;
                boolean matches = false;
                for (String label : rule.labels) {
                    if (label != null && label.trim().equalsIgnoreCase(pickup.label.trim())) matches = true;
                }
                if (matches && (result == null || pickup.date.compareTo(result.pickup.date) < 0)) {
                    result = new Match(pickup, rule);
                }
            }
        }
        return result;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String name = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (name.equals("københavns kommune")) return "københavn";
        return name.replaceFirst("\\s+kommune$", "");
    }
}
