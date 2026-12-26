package com.streamfinder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the 12-hour team game alert check and sets the next one. */
public class TeamAlertReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        if (!TeamAlerts.ACTION_CHECK.equals(intent.getAction())) {
            return;
        }
        final Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        final PendingResult pending = goAsync();
        Thread thread = new Thread(() -> {
            // Set the next check first, so a cut-off check does not stop the 12-hour cycle.
            TeamAlerts.scheduleNext(app);
            try {
                TeamAlerts.checkNow(app);
            } catch (Exception ignored) {
                // The next check tries again.
            } finally {
                pending.finish();
            }
        });
        thread.start();
    }
}
