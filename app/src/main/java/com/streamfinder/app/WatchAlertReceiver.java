package com.streamfinder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the 12-hour Watch list alert check and sets the next one. */
public class WatchAlertReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        if (!WatchAlerts.ACTION_CHECK.equals(intent.getAction())) {
            return;
        }
        final Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        final PendingResult pending = goAsync();
        Thread thread = new Thread(() -> {
            // Set the next check first, so a cut-off check does not stop the 12-hour cycle.
            WatchAlerts.scheduleNext(app);
            try {
                WatchAlerts.checkNow(app);
            } catch (Exception ignored) {
                // The next check tries again.
            } finally {
                pending.finish();
            }
        });
        thread.start();
    }
}
