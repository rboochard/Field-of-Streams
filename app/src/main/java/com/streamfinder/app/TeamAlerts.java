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

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Team game alerts. When the alerts are on, the app checks the upcoming games
 * for the favorite teams picked in Favorites and posts a phone alert for each
 * game that starts in the next 24 hours. Checks run when the alerts are turned
 * on, when a favorite team is added, when the Sports tab opens (at most once an
 * hour), and on a 12-hour alarm. Alerts stay on the phone. No account or server
 * is used.
 */
final class TeamAlerts {
    static final String PREFS = "streamfinder";
    static final String PREF_ON = "team_alerts_on";
    static final String PREF_SENT = "team_alerts_sent";
    static final String PREF_LAST_CHECKED = "team_alerts_last_checked";
    static final String CHANNEL_ID = "team_game_alerts";
    static final String ACTION_CHECK = "com.streamfinder.app.TEAM_ALERT_CHECK";
    static final long INTERVAL_MS = 12L * 60 * 60 * 1000;
    static final long LOOKAHEAD_MS = 24L * 60 * 60 * 1000;
    /** A game that was told about stays in the record for this long after its start. */
    static final long KEEP_MS = 6L * 60 * 60 * 1000;
    static final int MAX_PER_CHECK = 5;
    /** A background check must finish inside the broadcast time limit. */
    static final long MAX_CHECK_MS = 20_000;
    private static final Object LOCK = new Object();

    private TeamAlerts() {}

    static boolean isOn(Context context) {
        if (context == null) {
            return false;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ON, false);
    }

    /** When the last team game alert check finished, in milliseconds. 0 when none ran yet. */
    static long lastChecked(Context context) {
        if (context == null) {
            return 0L;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_CHECKED, 0L);
    }

    /** Turns team game alerts on or off. Turning on or off starts the alerts from a clean state. */
    static void setOn(Context context, boolean on) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!on) {
            clearPosted(app, prefs);
        }
        SharedPreferences.Editor editor = prefs.edit().putBoolean(PREF_ON, on)
                .remove(PREF_SENT).remove(PREF_LAST_CHECKED);
        if (!on) {
            // The widget no longer shows a next game when team game alerts are off.
            editor.remove(WidgetProvider.PREF_NEXT_GAME).remove(WidgetProvider.PREF_NEXT_GAME_AT);
        }
        editor.apply();
        if (on) {
            ensureScheduled(app);
        } else {
            cancelAlarm(app);
            WidgetProvider.refresh(app);
        }
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    // ---------------------------------------------------------------------
    // Check
    // ---------------------------------------------------------------------

    /**
     * Finds the upcoming games for the favorite teams and posts an alert for
     * each new game that starts in the next 24 hours. Runs on a background thread.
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
        List<Favorites.Team> teams = Favorites.loadTeams(prefs);
        if (teams.isEmpty()) {
            prefs.edit().remove(WidgetProvider.PREF_NEXT_GAME)
                    .remove(WidgetProvider.PREF_NEXT_GAME_AT).apply();
            WidgetProvider.refresh(app);
            return;
        }
        List<SportsClient.Event> found = fetchUpcoming(teams);
        if (found == null) {
            return; // Every team lookup failed. The next check tries again.
        }
        long now = System.currentTimeMillis();
        long windowEnd = now + LOOKAHEAD_MS;
        Set<String> seen = new HashSet<>();
        List<SportsClient.Event> upcoming = new ArrayList<>();
        for (SportsClient.Event event : found) {
            if (event == null || event.isFinal()) {
                continue;
            }
            String key = GameReminders.keyFor(event);
            if (!seen.add(key)) {
                continue;
            }
            if (event.startMillis <= now || event.startMillis > windowEnd) {
                continue;
            }
            upcoming.add(event);
        }
        Collections.sort(upcoming, new Comparator<SportsClient.Event>() {
            @Override
            public int compare(SportsClient.Event a, SportsClient.Event b) {
                return Long.compare(a.startMillis, b.startMillis);
            }
        });

        // Save the next game for the home-screen widget.
        if (upcoming.isEmpty()) {
            prefs.edit().remove(WidgetProvider.PREF_NEXT_GAME)
                    .remove(WidgetProvider.PREF_NEXT_GAME_AT).apply();
        } else {
            SportsClient.Event first = upcoming.get(0);
            prefs.edit().putString(WidgetProvider.PREF_NEXT_GAME,
                    "Next game: " + GameReminders.matchupFor(first) + " \u00B7 "
                            + GameReminders.timeText(first.startMillis))
                    .putLong(WidgetProvider.PREF_NEXT_GAME_AT, first.startMillis).apply();
        }
        WidgetProvider.refresh(app);

        // Two checks can run at once (the Sports tab and the 12-hour alarm), so read and write under one lock.
        synchronized (LOCK) {
            JSONObject sent = loadJson(prefs, PREF_SENT);
            boolean changed = false;
            for (String savedKey : keySet(sent)) {
                if (sent.optLong(savedKey, 0L) <= now - KEEP_MS) {
                    sent.remove(savedKey);
                    changed = true;
                }
            }
            int posted = 0;
            long started = System.currentTimeMillis();
            for (SportsClient.Event event : upcoming) {
                if (posted >= MAX_PER_CHECK) {
                    break;
                }
                if (System.currentTimeMillis() - started > MAX_CHECK_MS) {
                    break;
                }
                String key = GameReminders.keyFor(event);
                if (sent.has(key)) {
                    continue;
                }
                if (!postNotification(app, event)) {
                    continue;
                }
                try {
                    sent.put(key, event.startMillis);
                } catch (Exception ignored) {
                    // The alert still posted. The next check may alert again.
                }
                changed = true;
                posted++;
            }
            if (changed) {
                prefs.edit().putString(PREF_SENT, sent.toString()).apply();
            }
        }
        prefs.edit().putLong(PREF_LAST_CHECKED, System.currentTimeMillis()).apply();
    }

    /**
     * Loads the schedules for the favorite teams, the same way the Sports tab
     * does. Returns null when every team lookup failed.
     */
    private static List<SportsClient.Event> fetchUpcoming(List<Favorites.Team> teams) {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            Map<String, List<Favorites.Team>> byLeague = new LinkedHashMap<>();
            for (Favorites.Team team : teams) {
                if (team == null || team.id == null || team.id.isEmpty()
                        || team.leaguePath == null || team.leaguePath.isEmpty()) {
                    continue;
                }
                List<Favorites.Team> list = byLeague.get(team.leaguePath);
                if (list == null) {
                    list = new ArrayList<>();
                    byLeague.put(team.leaguePath, list);
                }
                list.add(team);
            }
            List<Future<List<SportsClient.Event>>> futures = new ArrayList<>();
            for (Map.Entry<String, List<Favorites.Team>> entry : byLeague.entrySet()) {
                final SportsClient.League league = leagueForPath(entry.getKey());
                if (league == null) {
                    continue;
                }
                final List<Favorites.Team> leagueTeams = entry.getValue();
                if (league.path.startsWith("soccer/")) {
                    futures.add(pool.submit(() -> {
                        List<SportsClient.Event> all = SportsClient.fetchLeagueUpcoming(league);
                        Set<String> ids = new HashSet<>();
                        for (Favorites.Team team : leagueTeams) {
                            ids.add(team.id);
                        }
                        List<SportsClient.Event> mine = new ArrayList<>();
                        for (SportsClient.Event event : all) {
                            if (ids.contains(event.homeId) || ids.contains(event.awayId)) {
                                mine.add(event);
                            }
                        }
                        return mine;
                    }));
                } else {
                    for (final Favorites.Team team : leagueTeams) {
                        futures.add(pool.submit(() -> SportsClient.fetchTeamSchedule(league, team.id)));
                    }
                }
            }
            if (futures.isEmpty()) {
                return new ArrayList<>();
            }
            List<SportsClient.Event> combined = new ArrayList<>();
            boolean anySuccess = false;
            long deadline = System.currentTimeMillis() + 18_000L;
            for (Future<List<SportsClient.Event>> future : futures) {
                try {
                    long wait = deadline - System.currentTimeMillis();
                    if (wait <= 0) {
                        future.cancel(true);
                        continue;
                    }
                    combined.addAll(future.get(wait, TimeUnit.MILLISECONDS));
                    anySuccess = true;
                } catch (Exception ignored) {
                    // One team schedule failed; keep the rest.
                }
            }
            return anySuccess ? combined : null;
        } finally {
            pool.shutdownNow();
        }
    }

    private static SportsClient.League leagueForPath(String path) {
        for (SportsClient.League league : SportsClient.LEAGUES) {
            if (league.path.equals(path)) {
                return league;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Alarms
    // ---------------------------------------------------------------------

    private static int requestCode(String key) {
        return ("fos_team_alert_" + key).hashCode();
    }

    private static Intent checkIntent(Context context) {
        Intent intent = new Intent(context, TeamAlertReceiver.class);
        intent.setAction(ACTION_CHECK);
        return intent;
    }

    private static PendingIntent alarmIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0x5742, checkIntent(context),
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
            PendingIntent existing = PendingIntent.getBroadcast(app, 0x5742, checkIntent(app),
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (existing != null) {
                return;
            }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + INTERVAL_MS, alarmIntent(app));
        } catch (Exception ignored) {
            // The check runs again the next time the Sports tab opens.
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
            // The next Sports tab visit tries again.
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

    // ---------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------

    private static boolean postNotification(Context app, SportsClient.Event event) {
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
                    "Team game alerts", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Alerts when a favorite team has a game in the next 24 hours");
            manager.createNotificationChannel(channel);
        }

        String title = GameReminders.matchupFor(event);
        StringBuilder meta = new StringBuilder();
        meta.append(GameReminders.timeText(event.startMillis));
        if (event.leagueLabel != null && !event.leagueLabel.isEmpty()) {
            meta.append(" \u00B7 ").append(event.leagueLabel);
        }
        String tv = TextUtils.join(" \u00B7 ", event.broadcasts);
        if (!tv.isEmpty()) {
            meta.append(" \u00B7 ").append(tv);
        }
        ServiceCatalog.Service service = GameReminders.firstWatchService(event);
        StringBuilder big = new StringBuilder();
        big.append(meta).append('\n');
        big.append("A favorite team has a game coming up.");
        if (service != null && service.name != null && !service.name.isEmpty()) {
            big.append(" Tap Open ").append(service.name).append(" to watch.");
        }
        big.append(" Tap to open Sports.");

        int code = requestCode(GameReminders.keyFor(event));
        Intent open = new Intent(app, MainActivity.class);
        open.setAction(GameReminders.ACTION_OPEN_SPORTS);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(app, code, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sports)
                .setColor(Ui.ACCENT)
                .setContentTitle(title)
                .setContentText(meta.toString())
                .setStyle(new Notification.BigTextStyle().bigText(big.toString()))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setGroup(CHANNEL_ID)
                .setContentIntent(content);

        PendingIntent watch = null;
        String actionLabel = "";
        if (service != null) {
            try {
                String pkg = service.pkg == null ? "" : service.pkg;
                String web = service.webUrl == null ? "" : service.webUrl;
                Intent launch = pkg.isEmpty() ? null
                        : app.getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    watch = PendingIntent.getActivity(app, code + 1, launch,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                } else if (!web.isEmpty()) {
                    Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(web));
                    view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    watch = PendingIntent.getActivity(app, code + 1, view,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                }
                if (watch != null) {
                    actionLabel = "Open " + (service.name == null || service.name.isEmpty()
                            ? "app" : service.name);
                }
            } catch (Exception ignored) {
                watch = null;
            }
        }
        if (watch != null) {
            builder.addAction(0, actionLabel, watch);
        }

        try {
            manager.notify(code, builder.build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Removes the alerts that are still in the notification shade. */
    private static void clearPosted(Context app, SharedPreferences prefs) {
        NotificationManager manager;
        try {
            manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (manager == null) {
            return;
        }
        for (String key : keySet(loadJson(prefs, PREF_SENT))) {
            try {
                manager.cancel(requestCode(key));
            } catch (Exception ignored) {
                // Nothing to remove.
            }
        }
    }

    private static JSONObject loadJson(SharedPreferences prefs, String prefKey) {
        String raw = prefs.getString(prefKey, "");
        if (raw == null || raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static List<String> keySet(JSONObject object) {
        List<String> keys = new ArrayList<>();
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) {
            keys.add(iterator.next());
        }
        return keys;
    }

    /** Text for the "Last checked" line on the team game alerts card. */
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
        String time = new SimpleDateFormat("h:mm a", Locale.getDefault()).format(date);
        if (sameYear && dayDiff == 0) {
            return "Last checked: Today, " + time;
        }
        if (sameYear && dayDiff == 1) {
            return "Last checked: Yesterday, " + time;
        }
        String pattern = sameYear ? "MMM d, h:mm a" : "MMM d, yyyy, h:mm a";
        return "Last checked: " + new SimpleDateFormat(pattern, Locale.getDefault()).format(date);
    }
}
