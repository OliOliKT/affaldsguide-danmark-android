package com.simpleweb.affaldsguidedanmark;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.ArrayList;
import java.util.List;

/** Favourites keep the provider's address ID and municipality, not just a display label. */
final class CalendarFavouriteAddresses {
    static final String KEY = "favourite_addresses";
    private CalendarFavouriteAddresses() {}

    static boolean matches(CalendarApi.Address a, CalendarApi.Address b) {
        return a != null && b != null && a.id.equals(b.id)
                && a.municipality.trim().equalsIgnoreCase(b.municipality.trim());
    }

    static boolean contains(List<CalendarApi.Address> addresses, CalendarApi.Address address) {
        for (CalendarApi.Address candidate : addresses) if (matches(candidate, address)) return true;
        return false;
    }

    static List<CalendarApi.Address> read(String json) {
        List<CalendarApi.Address> decoded = new Gson().fromJson(json,
                new TypeToken<List<CalendarApi.Address>>() {}.getType());
        List<CalendarApi.Address> result = new ArrayList<>();
        if (decoded == null) return result;
        for (CalendarApi.Address address : decoded) {
            if (address != null && address.id != null && !address.id.trim().isEmpty()
                    && address.municipality != null && !address.municipality.trim().isEmpty()
                    && address.label != null && !address.label.trim().isEmpty()
                    && !contains(result, address)) result.add(address);
        }
        return result;
    }

    static List<CalendarApi.Address> toggled(List<CalendarApi.Address> addresses, CalendarApi.Address address) {
        List<CalendarApi.Address> result = new ArrayList<>(addresses);
        if (contains(result, address)) result.removeIf(candidate -> matches(candidate, address));
        else result.add(address);
        return result;
    }

    static CalendarApi.Address find(List<CalendarApi.Address> addresses, CalendarApi.Address address) {
        for (CalendarApi.Address candidate : addresses) if (matches(candidate, address)) return candidate;
        return null;
    }

    static List<CalendarApi.Address> renamed(List<CalendarApi.Address> addresses,
                                            CalendarApi.Address address, String name) {
        List<CalendarApi.Address> result = new ArrayList<>();
        for (CalendarApi.Address candidate : addresses) {
            result.add(matches(candidate, address)
                    ? new CalendarApi.Address(candidate.municipality, candidate.id, candidate.label, name)
                    : candidate);
        }
        return result;
    }

    static List<CalendarApi.Address> widgetChoices(CalendarApi.Address current, List<CalendarApi.Address> favourites) {
        List<CalendarApi.Address> choices = new ArrayList<>();
        if (current != null) {
            CalendarApi.Address named = find(favourites, current);
            choices.add(named == null ? current : named);
        }
        for (CalendarApi.Address favourite : favourites)
            if (!contains(choices, favourite)) choices.add(favourite);
        return choices;
    }

    static CalendarApi.Address nextWidgetAddress(CalendarApi.Address current, List<CalendarApi.Address> favourites) {
        // Stable favourite order is important: putting the current address first on every
        // tap would otherwise alternate between two addresses and skip the rest.
        List<CalendarApi.Address> choices = new ArrayList<>(favourites);
        if (current != null && !contains(choices, current)) choices.add(0, current);
        if (choices.isEmpty()) return null;
        for (int i = 0; i < choices.size(); i++)
            if (matches(choices.get(i), current)) return choices.get((i + 1) % choices.size());
        return choices.get(0);
    }

    static String encode(List<CalendarApi.Address> addresses) { return new Gson().toJson(addresses); }
}
