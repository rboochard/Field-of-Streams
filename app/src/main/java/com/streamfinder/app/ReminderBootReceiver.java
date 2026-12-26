package com.streamfinder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Sets saved game reminders again after the phone starts or the app updates. */
public class ReminderBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            GameReminders.rescheduleAll(context);
            WatchAlerts.ensureScheduled(context);
            TeamAlerts.ensureScheduled(context);
            ShowAlerts.ensureScheduled(context);
            WidgetProvider.refresh(context);
            SportsWidgetProvider.refresh(context);
            SportsWidgetProvider.requestRefresh(context);
        }
    }
}
