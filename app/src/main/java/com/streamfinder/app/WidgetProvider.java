package com.streamfinder.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "Watch next" home-screen widget. Shows the next unwatched episode from the
 * watched history (show, episode code and title, air date), or "All caught up".
 * With no tracked show it shows the Watch list titles (up to three, newest
 * first or in the saved A to Z order). Tapping opens History (or the Watch
 * list for the Watch list view).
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
        /** True when the next episode comes from the Plex library. */
        boolean plex;
    }

    private static final int MAX_WATCH_ROWS = 3;
    private static final int[] WATCH_ROW_IDS = {
            R.id.widget_watch_row_1, R.id.widget_watch_row_2, R.id.widget_watch_row_3
    };
    private static final int[] WATCH_MAIN_IDS = {
            R.id.widget_watch_main_1, R.id.widget_watch_main_2, R.id.widget_watch_main_3
    };
    private static final int[] WATCH_META_IDS = {
            R.id.widget_watch_meta_1, R.id.widget_watch_meta_2, R.id.widget_watch_meta_3
    };

    private static RemoteViews buildViews(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);

        NextInfo next = findNextUp(context, prefs);
        List<Favorites.Title> watchList = Favorites.loadWatchList(prefs);
        int watchCount = watchList.size();

        String header;
        String description;
        String hint;
        String openAction = "";

        if (next != null && next.episode != null) {
            header = "Field of Streams \u00B7 Watch next";
            String title = next.show;
            String detail = next.episode.code();
            if (next.episode.title != null && !next.episode.title.isEmpty()) {
                detail += " \u00B7 " + next.episode.title;
            }
            String air = airDateText(next.episode.airdate);
            String footer = air.isEmpty() ? (next.plex ? "On your Plex" : "Next episode") : air;
            hint = watchCount > 0
                    ? "Watch list: " + watchCount + (watchCount == 1 ? " title" : " titles") + " \u00B7 Tap to open History"
                    : "Tap to open History";
            openAction = ACTION_OPEN_HISTORY;
            showNextBlock(views);
            views.setTextViewText(R.id.widget_next, title);
            views.setTextViewText(R.id.widget_detail, detail);
            views.setTextViewText(R.id.widget_footer, footer);
            description = "Field of Streams. " + title + ". " + detail + ". " + footer + ". " + hint + ".";
        } else if (next != null) {
            header = "Field of Streams \u00B7 Watch next";
            String title = next.show;
            String detail = "All caught up";
            String footer = "No unwatched episodes";
            hint = "Tap to open History";
            openAction = ACTION_OPEN_HISTORY;
            showNextBlock(views);
            views.setTextViewText(R.id.widget_next, title);
            views.setTextViewText(R.id.widget_detail, detail);
            views.setTextViewText(R.id.widget_footer, footer);
            description = "Field of Streams. " + title + ". " + detail + ". " + footer + ". " + hint + ".";
        } else if (watchCount > 0) {
            header = "Field of Streams \u00B7 Watch list";
            List<Favorites.Title> shown = watchTitlesForWidget(prefs, watchList);
            int rows = Math.min(shown.size(), MAX_WATCH_ROWS);
            StringBuilder desc = new StringBuilder("Field of Streams. Watch list. ");
            views.setViewVisibility(R.id.widget_next_block, View.GONE);
            views.setViewVisibility(R.id.widget_watch_block, View.VISIBLE);
            for (int i = 0; i < MAX_WATCH_ROWS; i++) {
                if (i < rows) {
                    Favorites.Title item = shown.get(i);
                    String kind = watchKind(item);
                    String meta = kind;
                    if (item.year > 0) {
                        meta += " \u00B7 " + item.year;
                    }
                    if (item.isPlex()) {
                        meta += " \u00B7 On your Plex";
                    }
                    views.setViewVisibility(WATCH_ROW_IDS[i], View.VISIBLE);
                    views.setTextViewText(WATCH_MAIN_IDS[i], item.title);
                    views.setTextViewText(WATCH_META_IDS[i], meta);
                    desc.append(item.title).append(", ").append(meta).append(". ");
                } else {
                    views.setViewVisibility(WATCH_ROW_IDS[i], View.GONE);
                }
            }
            hint = watchCount > rows
                    ? "Watch list: " + watchCount + " titles \u00B7 Tap to open"
                    : "Tap to open Watch list";
            desc.append(hint).append(".");
            description = desc.toString();
            openAction = WatchAlerts.ACTION_OPEN_WATCH;
        } else {
            header = "Field of Streams";
            String title = "Nothing to watch yet";
            String detail = "Mark episodes watched or add titles to your Watch list.";
            hint = "Tap to open Field of Streams";
            showNextBlock(views);
            views.setTextViewText(R.id.widget_next, title);
            views.setTextViewText(R.id.widget_detail, detail);
            views.setTextViewText(R.id.widget_footer, "");
            description = "Field of Streams. " + title + ". " + detail + ". " + hint + ".";
        }

        views.setTextViewText(R.id.widget_title, header);
        views.setTextViewText(R.id.widget_hint, hint);
        views.setContentDescription(R.id.widget_root, description);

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

    private static void showNextBlock(RemoteViews views) {
        views.setViewVisibility(R.id.widget_next_block, View.VISIBLE);
        views.setViewVisibility(R.id.widget_watch_block, View.GONE);
    }

    /**
     * Watch list titles in the order the Watch list shows by default: newest
     * first, or A to Z / Z to A when that sort is saved. Plex items stay in the
     * list, because they are part of the Watch list too.
     */
    private static List<Favorites.Title> watchTitlesForWidget(SharedPreferences prefs, List<Favorites.Title> saved) {
        List<Favorites.Title> list = new ArrayList<>();
        if (saved != null) {
            for (Favorites.Title title : saved) {
                if (title != null && title.title != null && !title.title.trim().isEmpty()) {
                    list.add(title);
                }
            }
        }
        String sort = prefs == null ? "recent" : prefs.getString("watch_sort", "recent");
        if ("az".equals(sort) || "za".equals(sort)) {
            final boolean backwards = "za".equals(sort);
            Collections.sort(list, new Comparator<Favorites.Title>() {
                @Override
                public int compare(Favorites.Title a, Favorites.Title b) {
                    String left = a.title == null ? "" : a.title.trim();
                    String right = b.title == null ? "" : b.title.trim();
                    int result = left.compareToIgnoreCase(right);
                    if (result == 0) {
                        result = left.compareTo(right);
                    }
                    return backwards ? -result : result;
                }
            });
        } else {
            // Recently added (and Watch now first, which needs live offers) uses newest first.
            Collections.reverse(list);
        }
        return list;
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

    /**
     * Finds the next unwatched episode for the first show in History that has
     * saved episode data: TVmaze data for a streaming show, or saved Plex
     * episodes for a Plex show.
     */
    private static NextInfo findNextUp(Context context, SharedPreferences prefs) {
        List<History.Entry> history = History.load(prefs);
        Set<String> seenShows = new HashSet<>();
        for (History.Entry entry : history) {
            if (entry == null || !entry.isEpisode()) {
                continue;
            }
            if (entry.isPlex()) {
                NextInfo plexInfo = plexNextUp(context, history, entry, seenShows);
                if (plexInfo != null) {
                    return plexInfo;
                }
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

    /**
     * Next episode for a Plex show in History. It uses the episodes saved on
     * the phone for that show. Returns null when they are not saved.
     */
    private static NextInfo plexNextUp(Context context, List<History.Entry> history,
                                       History.Entry entry, Set<String> seenShows) {
        if (context == null || entry == null || entry.showKey == null || entry.showKey.isEmpty()
                || entry.server == null || entry.server.isEmpty()) {
            return null;
        }
        String show = entry.show == null ? "" : entry.show.trim();
        if (show.isEmpty()) {
            return null;
        }
        if (!seenShows.add("plex|" + entry.server + "|" + entry.showKey)) {
            return null;
        }
        List<PlexClient.Item> episodes = PlexCache.loadEpisodes(context, entry.server, entry.showKey);
        if (episodes == null || episodes.isEmpty()) {
            return null;
        }
        int lastSeason = -1;
        int lastNumber = -1;
        boolean hasWatched = false;
        for (History.Entry other : history) {
            if (other == null || !other.isEpisode() || !other.isPlex()) {
                continue;
            }
            if (!entry.showKey.equals(other.showKey) || !entry.server.equals(other.server)) {
                continue;
            }
            if (!hasWatched || other.season > lastSeason
                    || (other.season == lastSeason && other.episode > lastNumber)) {
                lastSeason = other.season;
                lastNumber = other.episode;
                hasWatched = true;
            }
        }
        PlexClient.Item next = null;
        for (PlexClient.Item episode : episodes) {
            if (episode == null || episode.seasonIndex <= 0 || episode.episodeIndex <= 0) {
                continue;
            }
            boolean afterLast = !hasWatched || episode.seasonIndex > lastSeason
                    || (episode.seasonIndex == lastSeason && episode.episodeIndex > lastNumber);
            if (!afterLast) {
                continue;
            }
            if (next == null || episode.seasonIndex < next.seasonIndex
                    || (episode.seasonIndex == next.seasonIndex
                    && episode.episodeIndex < next.episodeIndex)) {
                next = episode;
            }
        }
        NextInfo info = new NextInfo();
        info.show = show;
        info.plex = true;
        if (next == null) {
            info.caughtUp = true;
        } else {
            TvMaze.Episode episode = new TvMaze.Episode();
            episode.season = next.seasonIndex;
            episode.number = next.episodeIndex;
            episode.title = next.title == null ? "" : next.title;
            info.episode = episode;
        }
        return info;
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
