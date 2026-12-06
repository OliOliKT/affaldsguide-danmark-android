package com.simpleweb.affaldsguidedanmark;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stores reminder preferences independently of the address currently on screen. */
final class CalendarAddressReminders {
    private CalendarAddressReminders() {}

    static String key(CalendarApi.Address address) {
        return Base64.encodeToString((address.municipality.trim().toLowerCase(java.util.Locale.ROOT)
                + "\n" + address.id).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
    }

    static SharedPreferences settings(Context context, CalendarApi.Address address) {
        return context.getSharedPreferences("calendar_reminders_" + key(address), Context.MODE_PRIVATE);
    }

    static synchronized void migrate(Context context) {
        SharedPreferences old = CalendarWidgetData.prefs(context);
        if (old.getBoolean("address_reminders_migrated", false)) return;
        CalendarApi.Address address = CalendarWidgetData.address(context);
        if (address != null) {
            SharedPreferences target = settings(context, address);
            if (!target.contains("reminders_enabled")) {
                if (!target.edit().putBoolean("reminders_enabled", old.getBoolean("reminders_enabled", false))
                        .putString("reminder_time", old.getString("reminder_time", "eveningBefore"))
                        .putStringSet("excluded_labels", old.getStringSet("excluded_labels", Collections.emptySet()))
                        .commit()) return;
            }
        }
        CalendarReminderWorker.clear(context);
        old.edit().putBoolean("address_reminders_migrated", true).commit();
    }

    static List<CalendarApi.Address> enabled(Context context) {
        List<CalendarApi.Address> addresses;
        try {
            addresses = CalendarFavouriteAddresses.read(CalendarWidgetData.prefs(context)
                    .getString(CalendarFavouriteAddresses.KEY, "[]"));
        } catch (Exception error) { addresses = new ArrayList<>(); }
        CalendarApi.Address current = CalendarWidgetData.address(context);
        if (current != null && !CalendarFavouriteAddresses.contains(addresses, current)) addresses.add(current);
        addresses.removeIf(address -> !settings(context, address).getBoolean("reminders_enabled", false));
        return addresses;
    }

    static synchronized void schedule(Context context, CalendarApi.Address address, List<CalendarApi.Pickup> pickups) {
        if (!CalendarFavouriteAddresses.contains(enabled(context), address)) return;
        SharedPreferences prefs = settings(context, address);
        CalendarReminderWorker.schedule(context, address, pickups,
                prefs.getStringSet("excluded_labels", Collections.emptySet()),
                prefs.getString("reminder_time", "eveningBefore"));
    }

    static synchronized void disable(Context context, CalendarApi.Address address) {
        if (address == null) return;
        settings(context, address).edit().putBoolean("reminders_enabled", false).commit();
        CalendarReminderWorker.clear(context, address);
    }
}
