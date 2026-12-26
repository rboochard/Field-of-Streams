package com.streamfinder.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "Watch next" home-screen widget. Shows the next unwatched episode from the
 * watched history (show, episode code and title, air date), or "All caught up".
 * With no tracked show it shows a title from the Watch list. Tapping opens
 * History (or the Watch list for the fallback).
 */
public class WidgetProvider extends AppWidgetProvider {
    static final String PREFS = "streamfinder";
    static final String ACTION_OPEN_HISTORY = "com.streamfinder.app.OPEN_HISTORY";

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

    private static final class NextInfo {
        String show = "";
        TvMaze.Episode episode;
        boolean caughtUp;
    }

    private static RemoteViews buildViews(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);

        NextInfo next = findNextUp(prefs);
        List<Favorites.Title> watchList = Favorites.loadWatchList(prefs);
        int watchCount = watchList.size();

        String header;
        String title;
        String detail;
        String footer;
        String hint;
        String openAction = "";

        if (next != null && next.episode != null) {
            header = "Field of Streams \u00B7 Watch next";
            title = next.show;
            detail = next.episode.code();
            if (next.episode.title != null && !next.episode.title.isEmpty()) {
                detail += " \u00B7 " + next.episode.title;
            }
            String air = airDateText(next.episode.airdate);
            footer = air.isEmpty() ? "Next episode" : air;
            hint = watchCount > 0
                    ? "Watch list: " + watchCount + (watchCount == 1 ? " title" : " titles") + " \u00B7 Tap to open History"
                    : "Tap to open History";
            openAction = ACTION_OPEN_HISTORY;
        } else if (next != null) {
            header = "Field of Streams \u00B7 Watch next";
            title = next.show;
            detail = "All caught up";
            footer = "No unwatched episodes";
            hint = "Tap to open History";
            openAction = ACTION_OPEN_HISTORY;
        } else if (watchCount > 0) {
            Favorites.Title first = chooseWatchTitle(watchList);
            header = "Field of Streams \u00B7 Watch list";
            title = first.title + (first.year > 0 ? " (" + first.year + ")" : "");
            detail = watchKind(first) + (first.isPlex() ? " \u00B7 On your Plex" : "");
            footer = "Watch list: " + watchCount + (watchCount == 1 ? " title" : " titles");
            hint = "Tap to open Watch list";
            openAction = WatchAlerts.ACTION_OPEN_WATCH;
        } else {
            header = "Field of Streams";
            title = "Nothing to watch yet";
            detail = "Mark episodes watched or add titles to your Watch list.";
            footer = "";
            hint = "Tap to open Field of Streams";
        }

        views.setTextViewText(R.id.widget_title, header);
        views.setTextViewText(R.id.widget_next, title);
        views.setTextViewText(R.id.widget_detail, detail);
        views.setTextViewText(R.id.widget_footer, footer);
        views.setTextViewText(R.id.widget_hint, hint);
        views.setContentDescription(R.id.widget_root,
                "Field of Streams. " + title + ". " + detail + ". " + footer + ". " + hint + ".");

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (!openAction.isEmpty()) {
            open.setAction(openAction);
        }
        int requestCode = ACTION_OPEN_HISTORY.equals(openAction) ? 0x5746
                : (WatchAlerts.ACTION_OPEN_WATCH.equals(openAction) ? 0x5747 : 0x5745);
        PendingIntent pending = PendingIntent.getActivity(context, requestCode, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        return views;
    }

    /** First non-Plex title on the Watch list, or the first title when all are Plex items. */
    private static Favorites.Title chooseWatchTitle(List<Favorites.Title> titles) {
        for (Favorites.Title title : titles) {
            if (title != null && !title.isPlex() && title.title != null && !title.title.isEmpty()) {
                return title;
            }
        }
        for (Favorites.Title title : titles) {
            if (title != null && title.title != null && !title.title.isEmpty()) {
                return title;
            }
        }
        return new Favorites.Title();
    }

    private static String watchKind(Favorites.Title title) {
        if (title.isShow()) {
            return "TV show";
        }
        if (title.isEpisode()) {
            return "Episode";
        }
        return "Movie";
    }

    /** Finds the next unwatched episode for the first show in History that has saved TVmaze data. */
    private static NextInfo findNextUp(SharedPreferences prefs) {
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
            NextInfo info = new NextInfo();
            info.show = show;
            TvMaze.Episode next = TvMaze.nextEpisode(episodes, lastSeason, lastNumber, hasWatched);
            if (next == null) {
                info.caughtUp = true;
            } else {
                info.episode = next;
            }
            return info;
        }
        return null;
    }

    /** "Airs today", "Airs Sat, Jan 2", or "Aired Feb 18, 2022" from a TVmaze date (yyyy-MM-dd). */
    private static String airDateText(String airdate) {
        if (airdate == null || airdate.trim().isEmpty()) {
            return "";
        }
        try {
            LocalDate date = LocalDate.parse(airdate.trim());
            LocalDate today = LocalDate.now();
            if (date.isBefore(today)) {
                return "Aired " + date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()));
            }
            if (date.equals(today)) {
                return "Airs today";
            }
            if (date.equals(today.plusDays(1))) {
                return "Airs tomorrow";
            }
            return "Airs " + date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()));
        } catch (Exception e) {
            return "Airs " + airdate.trim();
        }
    }
}
