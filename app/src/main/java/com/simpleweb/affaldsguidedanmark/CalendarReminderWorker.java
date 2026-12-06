package com.simpleweb.affaldsguidedanmark;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/** Durable, best-effort local reminders. Android may defer delivery to save battery. */
public final class CalendarReminderWorker extends Worker {
    private static final String TAG = "calendar-reminders";
    private static final String CHANNEL = "waste_collections";

    public CalendarReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return Result.success();
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return Result.success();
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                InfoPageText.get(context, "calendar.title"), NotificationManager.IMPORTANCE_DEFAULT));
        String addressKey = getInputData().getString("addressKey");
        CalendarApi.Address reminderAddress = null;
        List<CalendarApi.Address> enabled = CalendarAddressReminders.enabled(context);
        for (CalendarApi.Address candidate : enabled) {
            if (CalendarAddressReminders.key(candidate).equals(addressKey)) reminderAddress = candidate;
        }
        if (reminderAddress == null) return Result.success();
        String titleKey = getInputData().getBoolean("today", false) ? "calendar.reminderTitleToday" : "calendar.reminderTitle";
        String body = InfoPageText.get(context, "calendar.reminderBody")
                .replace("{0}", CalendarPickupLabels.display(context, getInputData().getString("labels") == null ? "" : getInputData().getString("labels")));
        if (enabled.size() > 1) body = reminderAddress.displayName() + " · " + body;
        Intent openCalendar = new Intent(context, MainActivity.class)
                .putExtra("open_calendar", true)
                .setData(android.net.Uri.parse("mitaffald://pickup/" + addressKey + "/" + getInputData().getString("pickupDate")))
                .putExtra("pickup_municipality", reminderAddress.municipality)
                .putExtra("pickup_address_id", reminderAddress.id)
                .putExtra("pickup_address_label", reminderAddress.label)
                .putExtra("pickup_date", getInputData().getString("pickupDate"))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, getInputData().getInt("id", 0), openCalendar,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        manager.notify(getInputData().getInt("id", 0), new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.bottom_menu_calendar_icon)
                .setContentTitle(InfoPageText.get(context, titleKey))
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build());
        return Result.success();
    }

    static void clear(Context context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG);
    }

    static void clear(Context context, CalendarApi.Address address) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG + "-" + CalendarAddressReminders.key(address));
    }

    static void schedule(Context context, CalendarApi.Address address, List<CalendarApi.Pickup> pickups, Set<String> excluded, String time) {
        clear(context, address);
        String addressKey = CalendarAddressReminders.key(address);
        java.time.Instant now = java.time.Instant.now();
        for (CalendarReminderPlan.Reminder reminder : CalendarReminderPlan.upcoming(
                pickups, excluded, time, now, ZoneId.systemDefault())) {
            boolean today = CalendarReminderPlan.timing(time).collectionDay;
            long delay = reminder.time.toInstant().toEpochMilli() - now.toEpochMilli();
            String id = addressKey + "-" + reminder.pickupDate;
            Data data = new Data.Builder().putString("addressKey", addressKey).putString("pickupDate", reminder.pickupDate.toString()).putString("labels", String.join(", ", reminder.labels))
                    .putBoolean("today", today).putInt("id", id.hashCode()).build();
            OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(CalendarReminderWorker.class)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS).setInputData(data).addTag(TAG).addTag(TAG + "-" + addressKey).build();
            WorkManager.getInstance(context).enqueueUniqueWork("calendar-reminder-" + id, ExistingWorkPolicy.REPLACE, work);
        }
    }
}
