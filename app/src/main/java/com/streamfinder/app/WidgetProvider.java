package com.streamfinder.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Home-screen widget. Shows the next unwatched episode from the watched
 * history (from saved TVmaze data), the count of titles on the Watch list, and
 * the next favorite team game when a check has saved one. Tap to open the app.
 */
public class WidgetProvider extends AppWidgetProvider {
    static final String PREFS = "streamfinder";
    static final String PREF_NEXT_GAME = "widget_next_game";
    /** Start time of the saved next game. The game line hides after it starts. */
    static final String PREF_NEXT_GAME_AT = "widget_next_game_at";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) {
            return;
        }
        for (int appWidgetId : appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(context));
        }
    }

    /** Draws the widget again on every home screen where it is placed. */
    static void refresh(Context context) {
        if (context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            if (manager == null) {
                return;
            }
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, WidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            RemoteViews views = buildViews(app);
            for (int id : ids) {
                manager.updateAppWidget(id, views);
            }
        } catch (Exception ignored) {
            // No widget on the home screen, or widgets are not available.
        }
    }

    private static RemoteViews buildViews(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);

        String nextUp = nextUpLine(prefs);
        views.setTextViewText(R.id.widget_next, nextUp);

        int watchCount = Favorites.loadWatchList(prefs).size();
        String game = prefs.getString(PREF_NEXT_GAME, "");
        long gameAt = prefs.getLong(PREF_NEXT_GAME_AT, 0L);
        if (gameAt > 0 && gameAt <= System.currentTimeMillis()) {
            game = "";
        }
        String detail;
        if (game != null && !game.isEmpty()) {
            detail = game;
        } else if (watchCount > 0) {
            detail = "Watch list: " + watchCount + (watchCount == 1 ? " title" : " titles");
        } else {
            detail = "Search, scores, and Plex inside";
        }
        views.setTextViewText(R.id.widget_detail, detail);
        views.setContentDescription(R.id.widget_root,
                "Field of Streams. " + nextUp + ". " + detail + ". Tap to open.");

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 0x5745, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        return views;
    }

    /** "Next up: Severance S02E04", or "All caught up: Severance", or the Watch list line. */
    private static String nextUpLine(SharedPreferences prefs) {
        List<History.Entry> history = History.load(prefs);
        Set<String> seenShows = new HashSet<>();
        for (History.Entry entry : history) {
            if (entry == null || !entry.isEpisode() || entry.isPlex()) {
                continue;
            }
            String show = entry.show == null ? "" : entry.show.trim();
            if (show.isEmpty() || entry.id == null || entry.id.isEmpty()) {
                continue;
            }
            String showKey = entry.id + "|" + show.toLowerCase(Locale.US);
            if (!seenShows.add(showKey)) {
                continue;
            }
            int showId = TvMaze.cachedShowId(prefs, show, entry.year);
            if (showId <= 0) {
                continue;
            }
            List<TvMaze.Episode> episodes = TvMaze.cachedEpisodes(prefs, showId);
            if (episodes == null) {
                continue;
            }
            int lastSeason = -1;
            int lastNumber = -1;
            boolean hasWatched = false;
            for (History.Entry other : history) {
                if (other == null || !other.isEpisode() || other.isPlex()) {
                    continue;
                }
                boolean sameShow = (other.id != null && other.id.equals(entry.id))
                        || (other.show != null && other.show.equalsIgnoreCase(show));
                if (!sameShow) {
                    continue;
                }
                if (!hasWatched || other.season > lastSeason
                        || (other.season == lastSeason && other.episode > lastNumber)) {
                    lastSeason = other.season;
                    lastNumber = other.episode;
                    hasWatched = true;
                }
            }
            TvMaze.Episode next = TvMaze.nextEpisode(episodes, lastSeason, lastNumber, hasWatched);
            if (next != null) {
                return "Next up: " + show + " " + next.code();
            }
            return "All caught up: " + show;
        }
        return "What to watch next";
    }
}
