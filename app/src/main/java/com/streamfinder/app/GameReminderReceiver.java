package com.streamfinder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives the alarm for a saved game reminder and shows its notification. */
public class GameReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        if (GameReminders.ACTION_REMIND.equals(intent.getAction())) {
            GameReminders.fire(context, intent.getStringExtra(GameReminders.EXTRA_KEY));
        }
    }
}
