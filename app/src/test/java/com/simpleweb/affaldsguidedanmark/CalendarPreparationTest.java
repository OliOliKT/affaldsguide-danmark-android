package com.simpleweb.affaldsguidedanmark;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.Test;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import static org.junit.Assert.*;

public class CalendarPreparationTest {
    private List<CalendarPreparation.Rule> rules() throws Exception {
        return new Gson().fromJson(new String(Files.readAllBytes(
                Paths.get("src/main/res/raw/calendar_preparation_data.json")), java.nio.charset.StandardCharsets.UTF_8),
                new TypeToken<List<CalendarPreparation.Rule>>() {}.getType());
    }

    @Test public void matchesMunicipalityAliasesAndPrefersToday() throws Exception {
        CalendarPreparation.Match match = CalendarPreparation.next(rules(), "Københavns Kommune",
                Arrays.asList(new CalendarApi.Pickup("2026-12-06", "", "Haveaffald"),
                        new CalendarApi.Pickup("2026-12-05", "", "Stort indbo")),
                LocalDate.of(2026, 12, 5));
        assertEquals("Stort indbo", match.pickup.label);
        assertTrue(match.rule.sourceURL.startsWith("https://"));
    }

    @Test public void municipalitySpecificBagInstructionsStaySeparate() throws Exception {
        List<CalendarApi.Pickup> pickups = Collections.singletonList(
                new CalendarApi.Pickup("2026-12-06", "", "Haveaffald"));
        CalendarPreparation.Match copenhagen = CalendarPreparation.next(rules(), "København", pickups, LocalDate.of(2026, 12, 5));
        CalendarPreparation.Match frederiksberg = CalendarPreparation.next(rules(), "Frederiksberg Kommune", pickups, LocalDate.of(2026, 12, 5));
        assertNotEquals(copenhagen.rule.guidance.get("da"), frederiksberg.rule.guidance.get("da"));
        assertTrue(frederiksberg.rule.guidance.get("da").contains("åbne"));
        assertNull(CalendarPreparation.next(rules(), "Aarhus", pickups, LocalDate.of(2026, 12, 5)));
    }

    @Test public void ignoresPastDistantAndUnmatchedCollections() throws Exception {
        assertNull(CalendarPreparation.next(rules(), "København", Arrays.asList(
                new CalendarApi.Pickup("2026-12-04", "", "Haveaffald"),
                new CalendarApi.Pickup("2026-12-07", "", "Haveaffald"),
                new CalendarApi.Pickup("2026-12-05", "", "Restaffald")), LocalDate.of(2026, 12, 5)));
    }

    @Test public void officialLinkCanBeShownWithoutInventingPreparationText() throws Exception {
        CalendarPreparation.Match match = CalendarPreparation.next(rules(), "Frederiksberg",
                Collections.singletonList(new CalendarApi.Pickup("2026-12-05", "", "Storskrald")),
                LocalDate.of(2026, 12, 5));
        assertNotNull(match);
        assertNull(match.rule.guidance);
        assertNotNull(match.rule.checkedDate);
    }
}
