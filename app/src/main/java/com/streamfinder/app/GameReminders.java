package com.streamfinder.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local game reminders. Each reminder stays on the phone. An alarm wakes the app
 * before the game starts, and the app posts a notification with an Open button
 * that starts the service app. No account or server is used.
 */
final class GameReminders {
    static final String PREFS = "streamfinder";
    static final String PREF_KEY = "game_reminders";
    static final String CHANNEL_ID = "game_reminders";
    static final String ACTION_OPEN_SPORTS = "com.streamfinder.app.OPEN_SPORTS";
    static final String ACTION_REMIND = "com.streamfinder.app.GAME_REMIND";
    static final String EXTRA_KEY = "reminder_key";
    static final String PREF_EXACT_ASKED = "reminder_exact_asked";

    private GameReminders() {}

    static final class Reminder {
        String key = "";
        String title = "";
        String league = "";
        String tv = "";
        long startMillis;
        int leadMinutes = 15;
        String servicePkg = "";
        String serviceName = "";
        String serviceWeb = "";

        JSONObject toJson() throws JSONException {
            JSONObject object = new JSONObject();
            object.put("key", key);
            object.put("title", title);
            object.put("league", league);
            object.put("tv", tv);
            object.put("startMillis", startMillis);
            object.put("leadMinutes", leadMinutes);
            object.put("servicePkg", servicePkg);
            object.put("serviceName", serviceName);
            object.put("serviceWeb", serviceWeb);
            return object;
        }

        static Reminder fromJson(JSONObject object) {
            Reminder reminder = new Reminder();
            reminder.key = object.optString("key", "");
            reminder.title = object.optString("title", "");
            reminder.league = object.optString("league", "");
            reminder.tv = object.optString("tv", "");
            reminder.startMillis = object.optLong("startMillis", 0L);
            reminder.leadMinutes = object.optInt("leadMinutes", 15);
            reminder.servicePkg = object.optString("servicePkg", "");
            reminder.serviceName = object.optString("serviceName", "");
            reminder.serviceWeb = object.optString("serviceWeb", "");
            return reminder;
        }
    }

    /** Stable key for a game, so a reminder matches the same game on every screen. */
    static String keyFor(SportsClient.Event event) {
        return event.leaguePath + ":" + event.id;
    }

    static String matchupFor(SportsClient.Event event) {
        String away = event.awayName == null ? "" : event.awayName;
        String home = event.homeName == null ? "" : event.homeName;
        if (away.isEmpty() && home.isEmpty()) {
            return "Sports game";
        }
        return away + " at " + home;
    }

    static Reminder fromEvent(SportsClient.Event event, int leadMinutes) {
        Reminder reminder = new Reminder();
        reminder.key = keyFor(event);
        reminder.title = matchupFor(event);
        reminder.league = event.leagueLabel == null ? "" : event.leagueLabel;
        reminder.tv = TextUtils.join(" \u00B7 ", event.broadcasts);
        reminder.startMillis = event.startMillis;
        reminder.leadMinutes = leadMinutes;
        ServiceCatalog.Service service = firstWatchService(event);
        if (service != null) {
            reminder.servicePkg = service.pkg;
            reminder.serviceName = service.name;
            reminder.serviceWeb = service.webUrl;
        }
        return reminder;
    }

    /** The first service for the TV names, from the watch list or from the broadcast names. */
    static ServiceCatalog.Service firstWatchService(SportsClient.Event event) {
        if (!event.watchServices.isEmpty()) {
            return event.watchServices.get(0);
        }
        for (String name : event.broadcasts) {
            ServiceCatalog.Service service = ServiceCatalog.serviceForBroadcast(name);
            if (service != null) {
                return service;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Storage
    // ---------------------------------------------------------------------

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<Reminder> load(Context context) {
        List<Reminder> list = new ArrayList<>();
        String raw = prefs(context).getString(PREF_KEY, "");
        if (raw == null || raw.isEmpty()) {
            return list;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                Reminder reminder = Reminder.fromJson(object);
                if (!reminder.key.isEmpty()) {
                    list.add(reminder);
                }
            }
        } catch (Exception ignored) {
            // A broken list is treated as empty.
        }
        return list;
    }

    private static void store(Context context, List<Reminder> list) {
        JSONArray array = new JSONArray();
        for (Reminder reminder : list) {
            try {
                array.put(reminder.toJson());
            } catch (JSONException ignored) {
                // Skip an entry that cannot be written.
            }
        }
        prefs(context).edit().putString(PREF_KEY, array.toString()).apply();
    }

    static Reminder find(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        for (Reminder reminder : load(context)) {
            if (reminder.key.equals(key)) {
                return reminder;
            }
        }
        return null;
    }

    /** Saves a reminder and sets its alarm. */
    static void put(Context context, Reminder reminder) {
        if (reminder == null || reminder.key.isEmpty()) {
            return;
        }
        List<Reminder> list = load(context);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key.equals(reminder.key)) {
                list.set(i, reminder);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(reminder);
        }
        store(context, list);
        schedule(context, reminder);
    }

    /** Removes the reminder and cancels its alarm. */
    static void remove(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        List<Reminder> list = load(context);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key.equals(key)) {
                list.remove(i);
            }
        }
        store(context, list);
        cancelAlarm(context, key);
    }

    /** Called when an alarm fires: shows the notification, then forgets the reminder. */
    static void fire(Context context, String key) {
        Reminder reminder = find(context, key);
        if (reminder == null) {
            return;
        }
        List<Reminder> list = load(context);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key.equals(key)) {
                list.remove(i);
            }
        }
        store(context, list);
        long now = System.currentTimeMillis();
        if (reminder.startMillis < now - 3L * 60 * 60 * 1000) {
            return; // The game ended long ago.
        }
        postNotification(context, reminder);
    }

    /**
     * Sets all saved reminders again after a reboot, app update, or app start.
     * Drops past games. Shows a reminder at once when its lead time passed
     * while the app was off and the game has not started yet.
     */
    static void rescheduleAll(Context context) {
        List<Reminder> list = load(context);
        long now = System.currentTimeMillis();
        List<Reminder> keep = new ArrayList<>();
        List<Reminder> notifyNow = new ArrayList<>();
        for (Reminder reminder : list) {
            if (reminder.startMillis <= now - 3L * 60 * 60 * 1000) {
                cancelAlarm(context, reminder.key);
                continue;
            }
            if (reminder.startMillis <= now) {
                cancelAlarm(context, reminder.key);
                continue; // The game already started.
            }
            long trigger = reminder.startMillis - reminder.leadMinutes * 60_000L;
            if (trigger <= now) {
                cancelAlarm(context, reminder.key);
                notifyNow.add(reminder);
            } else {
                keep.add(reminder);
            }
        }
        store(context, keep);
        for (Reminder reminder : keep) {
            schedule(context, reminder);
        }
        for (Reminder reminder : notifyNow) {
            postNotification(context, reminder);
        }
    }

    // ---------------------------------------------------------------------
    // Alarms
    // ---------------------------------------------------------------------

    private static int requestCode(String key) {
        return ("fos_reminder_" + key).hashCode();
    }

    private static PendingIntent alarmIntent(Context context, String key) {
        Intent intent = new Intent(context, GameReminderReceiver.class);
        intent.setAction(ACTION_REMIND);
        intent.putExtra(EXTRA_KEY, key);
        return PendingIntent.getBroadcast(context, requestCode(key), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void schedule(Context context, Reminder reminder) {
        long trigger = reminder.startMillis - reminder.leadMinutes * 60_000L;
        if (trigger <= System.currentTimeMillis()) {
            return;
        }
        AlarmManager alarms;
        try {
            alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (alarms == null) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 31 && alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger,
                        alarmIntent(context, reminder.key));
            } else {
                // Without the exact alarm permission, Android can delay this by a few minutes.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger,
                        alarmIntent(context, reminder.key));
            }
        } catch (Exception ignored) {
            // The reminder stays saved; the next app start tries again.
        }
    }

    private static void cancelAlarm(Context context, String key) {
        try {
            AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarms == null) {
                return;
            }
            PendingIntent pending = alarmIntent(context, key);
            alarms.cancel(pending);
            pending.cancel();
        } catch (Exception ignored) {
            // Nothing to cancel.
        }
    }

    // ---------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------

    static void postNotification(Context context, Reminder reminder) {
        if (reminder == null) {
            return;
        }
        NotificationManager manager;
        try {
            manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (manager == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Game reminders",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Alerts before a sports game starts");
            manager.createNotificationChannel(channel);
        }

        String pkg = reminder.servicePkg == null ? "" : reminder.servicePkg;
        String serviceName = reminder.serviceName == null ? "" : reminder.serviceName;
        String web = reminder.serviceWeb == null ? "" : reminder.serviceWeb;
        if (pkg.isEmpty() && serviceName.isEmpty() && reminder.tv != null) {
            for (String part : reminder.tv.split(" \u00B7 ")) {
                ServiceCatalog.Service service = ServiceCatalog.serviceForBroadcast(part);
                if (service != null) {
                    pkg = service.pkg;
                    serviceName = service.name;
                    web = service.webUrl;
                    break;
                }
            }
        }

        String title = reminder.title == null || reminder.title.isEmpty()
                ? "Sports game" : reminder.title;
        StringBuilder meta = new StringBuilder();
        meta.append("Starts ").append(timeText(reminder.startMillis));
        if (!reminder.league.isEmpty()) {
            meta.append(" \u00B7 ").append(reminder.league);
        }
        if (reminder.tv != null && !reminder.tv.isEmpty()) {
            meta.append(" \u00B7 ").append(reminder.tv);
        }
        String shortText = meta.toString();
        StringBuilder big = new StringBuilder();
        big.append(meta).append('\n');
        big.append("Reminder ").append(leadText(reminder.leadMinutes)).append(" before the game.");
        if (!serviceName.isEmpty()) {
            big.append(" Tap Open ").append(serviceName).append(" to watch.");
        }

        Intent open = new Intent(context, MainActivity.class);
        open.setAction(ACTION_OPEN_SPORTS);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, requestCode(reminder.key), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sports)
                .setColor(Ui.ACCENT)
                .setContentTitle(title)
                .setContentText(shortText)
                .setStyle(new Notification.BigTextStyle().bigText(big.toString()))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(content);

        PendingIntent watch = null;
        String actionLabel = "";
        try {
            Intent launch = pkg.isEmpty() ? null
                    : context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                watch = PendingIntent.getActivity(context, requestCode(reminder.key) + 1, launch,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                actionLabel = "Open " + (serviceName.isEmpty() ? "app" : serviceName);
            } else if (!web.isEmpty()) {
                Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(web));
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                watch = PendingIntent.getActivity(context, requestCode(reminder.key) + 1, view,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                actionLabel = "Open " + (serviceName.isEmpty() ? "website" : serviceName);
            }
        } catch (Exception ignored) {
            watch = null;
        }
        if (watch != null) {
            builder.addAction(0, actionLabel, watch);
        }

        try {
            manager.notify(requestCode(reminder.key), builder.build());
        } catch (Exception ignored) {
            // The notification could not be posted.
        }
    }

    static String leadText(int minutes) {
        if (minutes == 60) {
            return "1 hour";
        }
        if (minutes % 60 == 0 && minutes > 0) {
            return (minutes / 60) + " hours";
        }
        return minutes + " min";
    }

    static String timeText(long millis) {
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        LocalDate date = dateTime.toLocalDate();
        LocalDate today = LocalDate.now();
        String time = dateTime.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()));
        if (date.equals(today)) {
            return "Today, " + time;
        }
        if (date.equals(today.plusDays(1))) {
            return "Tomorrow, " + time;
        }
        return dateTime.format(DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.getDefault()));
    }
}
