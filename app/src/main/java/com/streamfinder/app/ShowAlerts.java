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
import android.os.Build;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.HashSet;

/**
 * New episode alerts for favorite TV shows. When alerts are on, the app checks
 * the favorite shows on Favorites with TVmaze and posts a phone alert for each
 * episode that airs today or in the next two days. Each episode alerts once.
 * Checks run when alerts are turned on, when the Favorites tab opens (at most
 * once an hour), and on a 12-hour alarm. No account or server is used.
 */
final class ShowAlerts {
    static final String PREFS = "streamfinder";
    static final String PREF_ON = "show_alerts_on";
    static final String PREF_SENT = "show_alerts_sent";
    static final String PREF_LAST_CHECKED = "show_alerts_last_checked";
    static final String CHANNEL_ID = "show_episode_alerts";
    static final String ACTION_CHECK = "com.streamfinder.app.SHOW_ALERT_CHECK";
    static final String ACTION_OPEN_FAVORITES = "com.streamfinder.app.OPEN_FAVORITES";
    static final long INTERVAL_MS = 12L * 60 * 60 * 1000;
    static final long LAST_CHECK_MS = 60L * 60 * 1000;
    static final int MAX_PER_CHECK = 5;
    static final long MAX_CHECK_MS = 20_000;
    private static final Object LOCK = new Object();

    private ShowAlerts() {}

    static boolean isOn(Context context) {
        if (context == null) {
            return false;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ON, false);
    }

    static long lastChecked(Context context) {
        if (context == null) {
            return 0L;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_CHECKED, 0L);
    }

    /** Turns new episode alerts on or off. Starts again from a clean state. */
    static void setOn(Context context, boolean on) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(PREF_ON, on).remove(PREF_SENT).remove(PREF_LAST_CHECKED).apply();
        if (on) {
            ensureScheduled(app);
        } else {
            cancelAlarm(app);
        }
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    /** Sets or cancels the alarm to match the saved on/off setting, after a backup restore. */
    static void sync(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        if (isOn(app)) {
            ensureScheduled(app);
        } else {
            cancelAlarm(app);
        }
    }

    /** Runs a check when alerts are on and the last check is more than an hour old. */
    static void checkIfDue(Context context) {
        Context app = appContext(context);
        if (app == null || !isOn(app)) {
            return;
        }
        if (System.currentTimeMillis() - lastChecked(app) < LAST_CHECK_MS) {
            return;
        }
        try {
            checkNow(app);
        } catch (Exception ignored) {
            // The next check tries again.
        }
    }

    /**
     * Checks the favorite shows and posts an alert for each new episode that
     * airs today or in the next two days. Runs on a background thread.
     */
    static void checkNow(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        List<Favorites.Title> all = Favorites.loadFavoriteTitles(prefs);
        List<Favorites.Title> shows = new ArrayList<>();
        for (Favorites.Title fav : all) {
            if (fav != null && fav.isShow() && !fav.isPlex()) {
                shows.add(fav);
            }
        }
        if (shows.isEmpty()) {
            prefs.edit().putLong(PREF_LAST_CHECKED, System.currentTimeMillis()).apply();
            return;
        }
        Calendar today = Calendar.getInstance();
        String todayKey = dateKey(today);
        Calendar limit = (Calendar) today.clone();
        limit.add(Calendar.DAY_OF_YEAR, 2);
        String limitKey = dateKey(limit);

        int posted = 0;
        long started = System.currentTimeMillis();
        for (Favorites.Title show : shows) {
            if (posted >= MAX_PER_CHECK || System.currentTimeMillis() - started > MAX_CHECK_MS) {
                break;
            }
            try {
                TvMaze.Show found = TvMaze.findShow(prefs, show.title, show.year);
                List<TvMaze.Episode> episodes = TvMaze.episodes(prefs, found.id);
                for (TvMaze.Episode ep : episodes) {
                    if (posted >= MAX_PER_CHECK || System.currentTimeMillis() - started > MAX_CHECK_MS) {
                        break;
                    }
                    if (ep == null || ep.season <= 0 || ep.number <= 0 || ep.airdate == null
                            || ep.airdate.isEmpty()) {
                        continue;
                    }
                    if (ep.airdate.compareTo(todayKey) < 0 || ep.airdate.compareTo(limitKey) > 0) {
                        continue;
                    }
                    String key = found.id + "|" + ep.season + "|" + ep.number;
                    synchronized (LOCK) {
                        JSONObject sent = loadSent(prefs);
                        pruneSent(sent, today);
                        if (sent.has(key)) {
                            continue;
                        }
                        if (postNotification(app, show.title, ep, todayKey)) {
                            try {
                                sent.put(key, ep.airdate);
                            } catch (Exception ignored) {
                                // The alert still posted.
                            }
                            prefs.edit().putString(PREF_SENT, sent.toString()).apply();
                            posted++;
                        }
                    }
                }
            } catch (Exception ignored) {
                // One show lookup failed; keep the rest.
            }
        }
        prefs.edit().putLong(PREF_LAST_CHECKED, System.currentTimeMillis()).apply();
    }

    private static JSONObject loadSent(SharedPreferences prefs) {
        String raw = prefs.getString(PREF_SENT, "");
        if (raw == null || raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Drops alert records for episodes that aired more than a week ago. */
    private static void pruneSent(JSONObject sent, Calendar today) {
        Calendar cut = (Calendar) today.clone();
        cut.add(Calendar.DAY_OF_YEAR, -7);
        String cutKey = dateKey(cut);
        List<String> remove = new ArrayList<>();
        Iterator<String> it = sent.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (sent.optString(key, "").compareTo(cutKey) < 0) {
                remove.add(key);
            }
        }
        for (String key : remove) {
            sent.remove(key);
        }
    }

    private static boolean postNotification(Context app, String showName, TvMaze.Episode ep, String todayKey) {
        NotificationManager manager;
        try {
            manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        } catch (Exception e) {
            return false;
        }
        if (manager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "New episode alerts", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Alerts when a favorite TV show has a new episode");
            manager.createNotificationChannel(channel);
        }
        String phrase = whenPhrase(ep.airdate, todayKey);
        String title = showName + ": " + ep.code() + " " + phrase;
        StringBuilder big = new StringBuilder();
        if (ep.title != null && !ep.title.isEmpty()) {
            big.append(ep.title).append(" \u00B7 ");
        }
        big.append(phrase);
        String date = airDateText(ep.airdate);
        if (!date.isEmpty()) {
            big.append(" (").append(date).append(")");
        }
        big.append(". Tap to open Favorites.");

        int code = ("fos_show_alert_" + showName + ep.season + "|" + ep.number).hashCode();
        Intent open = new Intent(app, MainActivity.class);
        open.setAction(ACTION_OPEN_FAVORITES);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(app, code, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_favorite)
                .setColor(Ui.ACCENT)
                .setContentTitle(title)
                .setContentText(ep.title == null || ep.title.isEmpty() ? phrase : ep.title)
                .setStyle(new Notification.BigTextStyle().bigText(big.toString()))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setGroup(CHANNEL_ID)
                .setContentIntent(content)
                .build();
        try {
            manager.notify(code, notification);
        } catch (Exception e) {
            return false;
        }
        return true;
    }

    private static String whenPhrase(String airdate, String todayKey) {
        if (todayKey.equals(airdate)) {
            return "is out today";
        }
        Calendar today = Calendar.getInstance();
        Calendar epDay = Calendar.getInstance();
        int[] ymd = splitDate(airdate);
        if (ymd == null) {
            return "is out now";
        }
        epDay.set(ymd[0], ymd[1] - 1, ymd[2]);
        int days = daysBetween(today, epDay);
        if (days <= 0) {
            return "is out today";
        }
        if (days == 1) {
            return "airs tomorrow";
        }
        return "airs in " + days + " days";
    }

    private static String airDateText(String airdate) {
        int[] ymd = splitDate(airdate);
        if (ymd == null) {
            return "";
        }
        Calendar day = Calendar.getInstance();
        day.set(ymd[0], ymd[1] - 1, ymd[2]);
        return new java.text.SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(new Date(day.getTimeInMillis()));
    }

    private static int[] splitDate(String airdate) {
        if (airdate == null) {
            return null;
        }
        String[] parts = airdate.split("-");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int daysBetween(Calendar from, Calendar to) {
        Calendar a = (Calendar) from.clone();
        Calendar b = (Calendar) to.clone();
        a.set(Calendar.HOUR_OF_DAY, 0);
        a.set(Calendar.MINUTE, 0);
        a.set(Calendar.SECOND, 0);
        a.set(Calendar.MILLISECOND, 0);
        b.set(Calendar.HOUR_OF_DAY, 0);
        b.set(Calendar.MINUTE, 0);
        b.set(Calendar.SECOND, 0);
        b.set(Calendar.MILLISECOND, 0);
        long diff = b.getTimeInMillis() - a.getTimeInMillis();
        return (int) Math.round(diff / (24.0 * 60 * 60 * 1000));
    }

    private static String dateKey(Calendar day) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH));
    }

    // ---------------------------------------------------------------------
    // Alarms
    // ---------------------------------------------------------------------

    private static Intent checkIntent(Context context) {
        Intent intent = new Intent(context, ShowAlertReceiver.class);
        intent.setAction(ACTION_CHECK);
        return intent;
    }

    private static PendingIntent alarmIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0x5744, checkIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static AlarmManager alarms(Context context) {
        try {
            return (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    /** Sets the next check when alerts are on and no check is set. */
    static void ensureScheduled(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        AlarmManager manager = alarms(app);
        if (manager == null) {
            return;
        }
        try {
            PendingIntent existing = PendingIntent.getBroadcast(app, 0x5744, checkIntent(app),
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (existing != null) {
                return;
            }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + INTERVAL_MS, alarmIntent(app));
        } catch (Exception ignored) {
            // The check runs again the next time the Favorites tab opens.
        }
    }

    /** Sets the check 12 hours from now, after a check just ran. */
    static void scheduleNext(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        AlarmManager manager = alarms(app);
        if (manager == null) {
            return;
        }
        try {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + INTERVAL_MS, alarmIntent(app));
        } catch (Exception ignored) {
            // The next Favorites tab visit tries again.
        }
    }

    private static void cancelAlarm(Context context) {
        AlarmManager manager = alarms(context);
        if (manager == null) {
            return;
        }
        try {
            PendingIntent pending = alarmIntent(context);
            manager.cancel(pending);
            pending.cancel();
        } catch (Exception ignored) {
            // Nothing to cancel.
        }
    }

    /** "Last checked: Today, 7:30 PM" text for the alerts card. */
    static String lastCheckedText(long when) {
        if (when <= 0) {
            return "Last checked: Not yet.";
        }
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(when);
        boolean sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR);
        int dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR);
        Date date = new Date(when);
        String time = new java.text.SimpleDateFormat("h:mm a", Locale.getDefault()).format(date);
        if (sameYear && dayDiff == 0) {
            return "Last checked: Today, " + time;
        }
        if (sameYear && dayDiff == 1) {
            return "Last checked: Yesterday, " + time;
        }
        String pattern = sameYear ? "MMM d, h:mm a" : "MMM d, yyyy, h:mm a";
        return "Last checked: " + new java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(date);
    }
}
