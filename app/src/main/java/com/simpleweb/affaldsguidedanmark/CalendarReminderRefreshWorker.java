package com.simpleweb.affaldsguidedanmark;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Refreshes every enabled address even when the user has switched to another one. */
public final class CalendarReminderRefreshWorker extends Worker {
    private static final String PERIODIC = "calendar-reminders-refresh";
    private static final String NOW = "calendar-reminders-refresh-now";

    public CalendarReminderRefreshWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    static void schedule(Context context) {
        WorkManager work = WorkManager.getInstance(context);
        if (CalendarAddressReminders.enabled(context).isEmpty()) {
            work.cancelUniqueWork(PERIODIC);
            work.cancelUniqueWork(NOW);
            return;
        }
        Constraints network = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(CalendarReminderRefreshWorker.class, 12, TimeUnit.HOURS)
                        .setConstraints(network).build());
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP,
                new OneTimeWorkRequest.Builder(CalendarReminderRefreshWorker.class).setConstraints(network).build());
    }

    @NonNull @Override public Result doWork() {
        boolean failed = false;
        Context context = getApplicationContext();
        for (CalendarApi.Address address : CalendarAddressReminders.enabled(context)) {
            if (isStopped()) return Result.success();
            try {
                List<CalendarApi.Pickup> pickups = CalendarApi.pickups(address);
                CalendarAddressReminders.schedule(context, address, pickups);
            } catch (Exception error) {
                // Preserve pending reminders for this address if a refresh fails.
                failed = true;
            }
        }
        return failed && getRunAttemptCount() < 2 ? Result.retry() : Result.success();
    }
}
