package com.streamfinder.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * "My Sports" home-screen widget. Shows live scores, final scores for a few
 * hours, and upcoming games for the favorite teams picked in Favorites.
 * Tapping a game row opens that team's games. Tapping elsewhere opens
 * Sports > Team > My teams. The refresh button checks ESPN again. Data is saved
 * on the phone for offline use and refreshed every 30 minutes, when the Sports
 * tab loads My teams, and when favorite teams change.
 */
public class SportsWidgetProvider extends AppWidgetProvider {
    static final String ACTION_REFRESH = "com.streamfinder.app.SPORTS_WIDGET_REFRESH";
    static final String ACTION_TICK = "com.streamfinder.app.SPORTS_WIDGET_TICK";
    static final String ACTION_OPEN_MY_TEAMS = "com.streamfinder.app.OPEN_MY_TEAMS";
    static final String ACTION_OPEN_TEAM = "com.streamfinder.app.OPEN_TEAM";
    static final String EXTRA_TEAM_ID = "sports_team_id";
    static final String EXTRA_TEAM_NAME = "sports_team_name";
    static final String EXTRA_LEAGUE_PATH = "sports_league_path";
    static final String EXTRA_LEAGUE_LABEL = "sports_league_label";
    private static final long FETCH_TIMEOUT_MS = 8000L;
    private static final int MAX_STORED = 8;
    private static final int REFRESH_REQUEST = 0x5750;
    private static final int OPEN_REQUEST = 0x5751;
    private static final int TICK_REQUEST = 0x5752;
    private static final int OPEN_ROW_REQUEST_BASE = 0x5760;
    /** How often the widget checks again while a live game is on screen. */
    private static final long LIVE_REFRESH_MS = 90_000L;
    /** Checks one minute after the next game start, to catch the start of a live game. */
    private static final long START_CHECK_DELAY_MS = 60_000L;
    /** How long a final score stays on the widget after it is first seen. */
    private static final long FINAL_KEEP_MS = 3L * 60 * 60 * 1000;
    /** Games that start within 6 hours get a countdown, and the countdown updates every 15 minutes. */
    private static final long SOON_WINDOW_MS = 6L * 60 * 60 * 1000;
    private static final long COUNTDOWN_REFRESH_MS = 15L * 60 * 1000;
    /** Used to estimate when a final game ended, when the widget has no earlier copy. */
    private static final long ESTIMATED_GAME_MS = 3L * 60 * 60 * 1000;
    private static final int LIVE_COLOR = 0xFFFFC857;

    private static final int[] ROW_IDS = {
            R.id.sports_row_1, R.id.sports_row_2, R.id.sports_row_3
    };
    private static final int[] MAIN_IDS = {
            R.id.sports_main_1, R.id.sports_main_2, R.id.sports_main_3
    };
    private static final int[] META_IDS = {
            R.id.sports_meta_1, R.id.sports_meta_2, R.id.sports_meta_3
    };

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) {
            return;
        }
        updateAll(context);
        fetchAsync(context);
        scheduleNext(context);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        scheduleNext(context);
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        cancelNext(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        if (context == null || appWidgetManager == null) {
            return;
        }
        try {
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, maxRows(appWidgetManager, appWidgetId)));
        } catch (Exception ignored) {
            // The next update draws the widget again.
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context != null && intent != null
                && (ACTION_REFRESH.equals(intent.getAction()) || ACTION_TICK.equals(intent.getAction()))) {
            updateAll(context);
            fetchAsync(context);
            return;
        }
        super.onReceive(context, intent);
    }

    /** Draws the widget again from saved data, without using the network. */
    static void refresh(Context context) {
        updateAll(context);
        scheduleNext(context);
    }

    /** Asks the widget to check ESPN again when it is placed on a home screen. */
    static void requestRefresh(Context context) {
        if (context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            if (manager == null) {
                return;
            }
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, SportsWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            Intent refresh = new Intent(app, SportsWidgetProvider.class);
            refresh.setAction(ACTION_REFRESH);
            app.sendBroadcast(refresh);
        } catch (Exception ignored) {
            // No widget on the home screen, or widgets are not available.
        }
    }

    private static void updateAll(Context context) {
        if (context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            if (manager == null) {
                return;
            }
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, SportsWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            for (int id : ids) {
                manager.updateAppWidget(id, buildViews(app, maxRows(manager, id)));
            }
        } catch (Exception ignored) {
            // No widget on the home screen, or widgets are not available.
        }
    }

    /** Two games fit a 3 x 2 widget; taller widgets show up to three. */
    private static int maxRows(AppWidgetManager manager, int appWidgetId) {
        try {
            Bundle options = manager.getAppWidgetOptions(appWidgetId);
            int height = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
            return height >= 145 ? 3 : 2;
        } catch (Exception e) {
            return 2;
        }
    }

    private void fetchAsync(Context context) {
        final Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        android.content.BroadcastReceiver.PendingResult pending;
        try {
            pending = goAsync();
        } catch (Exception e) {
            return;
        }
        final android.content.BroadcastReceiver.PendingResult result = pending;
        Thread thread = new Thread(() -> {
            try {
                SharedPreferences prefs = app.getSharedPreferences(WidgetProvider.PREFS, Context.MODE_PRIVATE);
                List<Favorites.Team> teams = Favorites.loadTeams(prefs);
                if (teams.isEmpty()) {
                    return;
                }
                String key = teamsKey(teams);
                List<SportsClient.Event> found = TeamAlerts.fetchTeamEvents(teams, FETCH_TIMEOUT_MS);
                if (found == null) {
                    return;
                }
                SportsCache.Saved previous = SportsCache.loadMyGames(app, key);
                long now = System.currentTimeMillis();
                stampFinals(found, previous.events, now);
                SportsCache.saveMyGames(app, key, selectGames(found, now));
            } catch (Exception ignored) {
                // Keep the saved games.
            } finally {
                updateAll(app);
                scheduleNext(app);
                try {
                    if (result != null) {
                        result.finish();
                    }
                } catch (Exception ignored) {
                    // The broadcast already finished.
                }
            }
        }, "sports-widget-fetch");
        thread.start();
    }

    /**
     * Sets the next check from the saved games, without using the network.
     * While a live game is shown, checks again in 90 seconds. With no live
     * game, sets checks for the next game start, for countdown updates when a
     * game starts soon, and for the end of a final score's stay. With no
     * widget on the home screen, cancels the check.
     */
    static void scheduleNext(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            int[] ids = manager == null ? null
                    : manager.getAppWidgetIds(new ComponentName(app, SportsWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                cancelNext(app);
                return;
            }
            SharedPreferences prefs = app.getSharedPreferences(WidgetProvider.PREFS, Context.MODE_PRIVATE);
            List<Favorites.Team> teams = Favorites.loadTeams(prefs);
            if (teams.isEmpty()) {
                cancelNext(app);
                return;
            }
            long now = System.currentTimeMillis();
            SportsCache.Saved saved = SportsCache.loadMyGames(app, teamsKey(teams));
            List<SportsClient.Event> games = selectGames(saved.events, now);
            if (games.isEmpty()) {
                cancelNext(app);
                return;
            }
            boolean live = false;
            long earliest = Long.MAX_VALUE;
            long earliestExpiry = Long.MAX_VALUE;
            for (SportsClient.Event game : games) {
                if (game == null) {
                    continue;
                }
                if (game.isLive()) {
                    live = true;
                    break;
                }
                if (game.isFinal()) {
                    if (game.finalSeenMillis > 0) {
                        long expiry = game.finalSeenMillis + FINAL_KEEP_MS;
                        if (expiry < earliestExpiry) {
                            earliestExpiry = expiry;
                        }
                    }
                    continue;
                }
                if (game.startMillis > 0 && game.startMillis < earliest) {
                    earliest = game.startMillis;
                }
            }
            long trigger = Long.MAX_VALUE;
            if (live) {
                trigger = now + LIVE_REFRESH_MS;
            } else {
                if (earliest != Long.MAX_VALUE) {
                    long startCheck = earliest + START_CHECK_DELAY_MS;
                    if (startCheck < now + LIVE_REFRESH_MS) {
                        // The start time has just passed, or is about to pass: check soon.
                        startCheck = now + LIVE_REFRESH_MS;
                    }
                    trigger = Math.min(trigger, startCheck);
                    if (earliest > now && earliest - now <= SOON_WINDOW_MS) {
                        long countdownTick = now + COUNTDOWN_REFRESH_MS;
                        if (countdownTick < trigger) {
                            trigger = countdownTick;
                        }
                    }
                }
                if (earliestExpiry != Long.MAX_VALUE && earliestExpiry > now) {
                    trigger = Math.min(trigger, earliestExpiry);
                }
            }
            if (trigger == Long.MAX_VALUE) {
                cancelNext(app);
                return;
            }
            setAlarm(app, trigger);
        } catch (Exception ignored) {
            // The normal 30-minute widget update still runs.
        }
    }

    private static PendingIntent tickIntent(Context app) {
        Intent tick = new Intent(app, SportsWidgetProvider.class);
        tick.setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(app, TICK_REQUEST, tick,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(Context app, long triggerAt) {
        AlarmManager manager;
        try {
            manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (manager == null) {
            return;
        }
        PendingIntent pending = tickIntent(app);
        try {
            manager.cancel(pending);
        } catch (Exception ignored) {
            // No old check to replace.
        }
        try {
            if (Build.VERSION.SDK_INT >= 31 && manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending);
            } else {
                // Without the exact alarm permission, Android can delay this check a few minutes.
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending);
            }
        } catch (Exception ignored) {
            // The normal 30-minute widget update still runs.
        }
    }

    private static void cancelNext(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        try {
            AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) {
                return;
            }
            PendingIntent pending = tickIntent(app);
            manager.cancel(pending);
            pending.cancel();
        } catch (Exception ignored) {
            // Nothing to cancel.
        }
    }

    private static String teamsKey(List<Favorites.Team> teams) {
        StringBuilder key = new StringBuilder();
        for (Favorites.Team team : teams) {
            if (team != null) {
                key.append(team.key()).append(';');
            }
        }
        return key.toString();
    }

    /**
     * Keeps live games first, then final games from the last few hours, then
     * upcoming games, without duplicates.
     */
    private static List<SportsClient.Event> selectGames(List<SportsClient.Event> events, long now) {
        Set<String> seen = new HashSet<>();
        List<SportsClient.Event> out = new ArrayList<>();
        for (SportsClient.Event event : events) {
            if (event == null) {
                continue;
            }
            String key = GameReminders.keyFor(event);
            if (!seen.add(key)) {
                continue;
            }
            if (event.isFinal()) {
                if (event.finalSeenMillis <= 0 || now - event.finalSeenMillis > FINAL_KEEP_MS) {
                    continue;
                }
            } else if (!event.isLive() && event.startMillis < now - 15L * 60 * 1000) {
                continue;
            }
            if (event.awayName == null || event.awayName.isEmpty()
                    || event.homeName == null || event.homeName.isEmpty()) {
                continue;
            }
            out.add(event);
        }
        Collections.sort(out, new Comparator<SportsClient.Event>() {
            @Override
            public int compare(SportsClient.Event a, SportsClient.Event b) {
                int groupA = groupOf(a);
                int groupB = groupOf(b);
                if (groupA != groupB) {
                    return Integer.compare(groupA, groupB);
                }
                if (groupA == 1) {
                    int bySeen = Long.compare(b.finalSeenMillis, a.finalSeenMillis);
                    if (bySeen != 0) {
                        return bySeen;
                    }
                    return Long.compare(b.startMillis, a.startMillis);
                }
                return Long.compare(a.startMillis, b.startMillis);
            }
        });
        if (out.size() > MAX_STORED) {
            return new ArrayList<>(out.subList(0, MAX_STORED));
        }
        return out;
    }

    private static int groupOf(SportsClient.Event event) {
        if (event.isLive()) {
            return 0;
        }
        return event.isFinal() ? 1 : 2;
    }

    /** Sets or keeps the time a final game was first seen, so it shows for a few hours. */
    private static void stampFinals(List<SportsClient.Event> found, List<SportsClient.Event> previous, long now) {
        Map<String, SportsClient.Event> oldFinals = new HashMap<>();
        if (previous != null) {
            for (SportsClient.Event old : previous) {
                if (old != null && old.isFinal() && old.finalSeenMillis > 0) {
                    oldFinals.put(GameReminders.keyFor(old), old);
                }
            }
        }
        for (SportsClient.Event event : found) {
            if (event == null) {
                continue;
            }
            if (!event.isFinal()) {
                event.finalSeenMillis = 0L;
                continue;
            }
            SportsClient.Event old = oldFinals.get(GameReminders.keyFor(event));
            if (old != null) {
                event.finalSeenMillis = old.finalSeenMillis;
            } else if (event.startMillis > 0) {
                event.finalSeenMillis = Math.min(now, event.startMillis + ESTIMATED_GAME_MS);
            } else {
                event.finalSeenMillis = now;
            }
        }
    }

    private static RemoteViews buildViews(Context context, int maxRows) {
        SharedPreferences prefs = context.getSharedPreferences(WidgetProvider.PREFS, Context.MODE_PRIVATE);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_sports);
        List<Favorites.Team> teams = Favorites.loadTeams(prefs);

        StringBuilder desc = new StringBuilder("My Sports. ");
        if (teams.isEmpty()) {
            views.setTextViewText(R.id.sports_updated, "");
            setRow(views, 0, "Add favorite teams", "Pick teams in Favorites to see scores here.", false);
            hideRow(views, 1);
            hideRow(views, 2);
            desc.append("Add favorite teams in Favorites. Tap to open Sports.");
        } else {
            long now = System.currentTimeMillis();
            SportsCache.Saved saved = SportsCache.loadMyGames(context, teamsKey(teams));
            List<SportsClient.Event> games = selectGames(saved.events, now);
            if (saved.savedAt > 0) {
                views.setTextViewText(R.id.sports_updated, "Updated " + timeOnly(saved.savedAt));
            } else {
                views.setTextViewText(R.id.sports_updated, "Updating\u2026");
            }
            if (games.isEmpty()) {
                if (saved.savedAt > 0) {
                    setRow(views, 0, "No games coming up", "None for your teams in the next 8 days.", false);
                    desc.append("No games coming up for your favorite teams. Tap to open Sports.");
                } else {
                    setRow(views, 0, "Updating scores\u2026", "Live scores and upcoming games for your teams.", false);
                    desc.append("Updating scores. Tap to open Sports.");
                }
                hideRow(views, 1);
                hideRow(views, 2);
            } else {
                int shown = Math.min(games.size(), Math.max(1, Math.min(3, maxRows)));
                for (int i = 0; i < 3; i++) {
                    if (i < shown) {
                        SportsClient.Event event = games.get(i);
                        String[] text = rowText(event, now);
                        setRow(views, i, text[0], text[1], event.isLive());
                        Favorites.Team team = favoriteFor(event, teams);
                        if (team != null) {
                            views.setOnClickPendingIntent(ROW_IDS[i], openTeamPending(context, i, team, event));
                        }
                        desc.append(text[0]).append(", ").append(text[1]).append(". ");
                    } else {
                        hideRow(views, i);
                    }
                }
                desc.append("Tap a game to open that team's games. Tap the footer for My teams in Sports.");
            }
        }
        views.setContentDescription(R.id.sports_root, desc.toString());

        Intent open = new Intent(context, MainActivity.class);
        open.setAction(ACTION_OPEN_MY_TEAMS);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPending = PendingIntent.getActivity(context, OPEN_REQUEST, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.sports_root, openPending);

        Intent refresh = new Intent(context, SportsWidgetProvider.class);
        refresh.setAction(ACTION_REFRESH);
        PendingIntent refreshPending = PendingIntent.getBroadcast(context, REFRESH_REQUEST, refresh,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.sports_refresh, refreshPending);
        return views;
    }

    private static void setRow(RemoteViews views, int index, String main, String meta, boolean live) {
        views.setViewVisibility(ROW_IDS[index], View.VISIBLE);
        views.setTextViewText(MAIN_IDS[index], main);
        views.setTextViewText(META_IDS[index], meta);
        views.setTextColor(MAIN_IDS[index], live ? LIVE_COLOR : 0xFFFFFFFF);
        views.setTextColor(META_IDS[index], live ? LIVE_COLOR : 0xFFB8B8C0);
    }

    private static void hideRow(RemoteViews views, int index) {
        views.setViewVisibility(ROW_IDS[index], View.GONE);
    }

    /** Team name for a widget line: the full name when it fits, otherwise the nickname or abbreviation. */
    private static String teamName(String name, String abbr) {
        String value = name == null ? "" : name.trim();
        String shortName = abbr == null ? "" : abbr.trim();
        if (value.length() <= 13) {
            return value;
        }
        int space = value.lastIndexOf(' ');
        if (space > 0 && space < value.length() - 1) {
            String nick = value.substring(space + 1).trim();
            if (nick.length() >= 3) {
                return nick;
            }
        }
        if (!shortName.isEmpty()) {
            return shortName;
        }
        return value;
    }

    /** Main line and small line for one game. */
    private static String[] rowText(SportsClient.Event event, long now) {
        String away = teamName(event.awayName, event.awayAbbr);
        String home = teamName(event.homeName, event.homeAbbr);
        if (event.isFinal()) {
            String main = scoreLine(event, away, home);
            StringBuilder meta = new StringBuilder("FINAL");
            appendLeagueAndTv(meta, event);
            return new String[]{main, meta.toString()};
        }
        if (event.isLive()) {
            String main = scoreLine(event, away, home);
            String status = event.shortDetail == null || event.shortDetail.trim().isEmpty()
                    ? (event.statusLabel == null || event.statusLabel.trim().isEmpty()
                    ? "Live" : event.statusLabel.trim())
                    : event.shortDetail.trim();
            StringBuilder meta = new StringBuilder("LIVE \u00B7 ").append(status);
            appendLeagueAndTv(meta, event);
            return new String[]{main, meta.toString()};
        }
        String main = away + " at " + home;
        StringBuilder meta = new StringBuilder();
        String countdown = countdownText(event.startMillis, now);
        if (!countdown.isEmpty()) {
            meta.append(countdown).append(" \u00B7 ").append(timeOnly(event.startMillis));
        } else {
            meta.append(GameReminders.timeText(event.startMillis));
        }
        appendLeagueAndTv(meta, event);
        return new String[]{main, meta.toString()};
    }

    private static String scoreLine(SportsClient.Event event, String away, String home) {
        String awayScore = event.awayScore == null ? "" : event.awayScore.trim();
        String homeScore = event.homeScore == null ? "" : event.homeScore.trim();
        if (!awayScore.isEmpty() && !homeScore.isEmpty()) {
            return away + " " + awayScore + " \u2013 " + home + " " + homeScore;
        }
        return away + " at " + home;
    }

    private static void appendLeagueAndTv(StringBuilder meta, SportsClient.Event event) {
        if (event.leagueLabel != null && !event.leagueLabel.isEmpty()) {
            meta.append(" \u00B7 ").append(event.leagueLabel);
        }
        if (event.broadcasts != null && !event.broadcasts.isEmpty()) {
            String tv = event.broadcasts.get(0);
            if (tv != null && !tv.isEmpty()) {
                meta.append(" \u00B7 ").append(tv);
            }
        }
    }

    /** Countdown for games that start within 6 hours; empty for later games. */
    private static String countdownText(long startMillis, long now) {
        long diff = startMillis - now;
        if (diff > SOON_WINDOW_MS) {
            return "";
        }
        if (diff <= 0) {
            return "starting now";
        }
        long minutes = (diff + 59_999L) / 60_000L;
        if (minutes < 60) {
            return "in " + minutes + " min";
        }
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (rest == 0) {
            return "in " + hours + (hours == 1 ? " hr" : " hrs");
        }
        return "in " + hours + " hr " + rest + " min";
    }

    /** The first favorite team in this game, so a row tap opens that team's games. */
    private static Favorites.Team favoriteFor(SportsClient.Event event, List<Favorites.Team> teams) {
        if (event == null || teams == null) {
            return null;
        }
        Favorites.Team fallback = null;
        for (Favorites.Team team : teams) {
            if (team == null || team.id == null || team.id.isEmpty()) {
                continue;
            }
            if (!team.id.equals(event.homeId) && !team.id.equals(event.awayId)) {
                continue;
            }
            if (event.leaguePath != null && event.leaguePath.equals(team.leaguePath)) {
                return team;
            }
            if (fallback == null) {
                fallback = team;
            }
        }
        return fallback;
    }

    private static PendingIntent openTeamPending(Context context, int row, Favorites.Team team,
                                                 SportsClient.Event event) {
        Intent open = new Intent(context, MainActivity.class);
        open.setAction(ACTION_OPEN_TEAM);
        open.putExtra(EXTRA_TEAM_ID, team.id == null ? "" : team.id);
        open.putExtra(EXTRA_TEAM_NAME, team.name == null ? "" : team.name);
        String path = team.leaguePath != null && !team.leaguePath.isEmpty()
                ? team.leaguePath : (event.leaguePath == null ? "" : event.leaguePath);
        String label = team.leagueLabel != null && !team.leagueLabel.isEmpty()
                ? team.leagueLabel : (event.leagueLabel == null ? "" : event.leagueLabel);
        open.putExtra(EXTRA_LEAGUE_PATH, path);
        open.putExtra(EXTRA_LEAGUE_LABEL, label);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, OPEN_ROW_REQUEST_BASE + row, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String timeOnly(long millis) {
        return new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date(millis));
    }
}
