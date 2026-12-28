package com.streamfinder.app;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Watched history. Movies and episodes the user marked as watched stay on the
 * phone, newest first. Plex movies and episodes marked watched in the app, or
 * finished in the player, are saved here too.
 */
final class History {
    static final String PREFS = "streamfinder";
    static final String PREF_KEY = "watched_history";
    static final int MAX_ENTRIES = 100;

    private History() {}

    static final class Entry {
        public String id = "";
        /** Empty for a JustWatch movie, "plex" for a Plex movie or episode. */
        public String source = "";
        /** "MOVIE" or "EPISODE". */
        public String type = "MOVIE";
        /** Movie title, or the episode title for an episode. */
        public String title = "";
        /** Show title for an episode. */
        public String show = "";
        /** Plex server key for a Plex entry, used to find saved episodes for the widget. */
        public String server = "";
        /** Plex show rating key for a Plex episode, or empty. */
        public String showKey = "";
        public int season = -1;
        public int episode = -1;
        public int year = 0;
        public String posterUrl = "";
        public String thumb = "";
        public String overview = "";
        public String justWatchUrl = "";
        public long watchedAt;

        public boolean isPlex() {
            return "plex".equals(source);
        }

        public boolean isEpisode() {
            return "EPISODE".equals(type);
        }

        public String key() {
            if (isPlex()) {
                String base = id == null || id.isEmpty()
                        ? (title == null ? "" : title).toLowerCase(Locale.US) : id;
                return "plex:" + base;
            }
            String value = id == null ? "" : id;
            // Each JustWatch episode gets its own key, so episodes of one show do not replace each other.
            String suffix = isEpisode() ? "|s" + season + "e" + episode : "";
            if (!value.isEmpty()) {
                return value + suffix;
            }
            return ((title == null ? "" : title) + "|" + year + suffix).toLowerCase(Locale.US);
        }

        /** Full name for the list: the movie title, or "Show · S01E01 · Episode". */
        public String rowTitle() {
            if (!isEpisode()) {
                return title == null ? "" : title;
            }
            StringBuilder builder = new StringBuilder();
            String showName = show == null ? "" : show;
            if (!showName.isEmpty()) {
                builder.append(showName);
            }
            if (season >= 0 || episode >= 0) {
                if (builder.length() > 0) {
                    builder.append(" \u00B7 ");
                }
                builder.append(String.format(Locale.US, "S%02dE%02d",
                        Math.max(season, 0), Math.max(episode, 0)));
            }
            if (title != null && !title.isEmpty()) {
                if (builder.length() > 0) {
                    builder.append(" \u00B7 ");
                }
                builder.append(title);
            }
            return builder.length() == 0 ? "Episode" : builder.toString();
        }

        /** Saved details as a Favorites entry, for a JustWatch lookup by name and year. */
        Favorites.Title toFavoritesTitle() {
            Favorites.Title fav = new Favorites.Title();
            fav.id = id;
            fav.type = isEpisode() ? "EPISODE" : "MOVIE";
            fav.title = rowTitle();
            fav.year = year;
            fav.posterUrl = posterUrl;
            fav.overview = overview;
            fav.justWatchUrl = justWatchUrl;
            fav.source = source;
            fav.thumb = thumb;
            return fav;
        }

        /** Saved details to open the title screen when the JustWatch lookup fails. */
        JustWatchClient.Title toTitle() {
            JustWatchClient.Title title = new JustWatchClient.Title();
            title.id = id;
            title.type = "MOVIE";
            title.title = this.title;
            title.year = year;
            title.posterUrl = posterUrl;
            title.overview = overview;
            title.justWatchUrl = justWatchUrl;
            return title;
        }

        /** Saved details to open the Plex screen. The Plex screen loads the full item again. */
        PlexClient.Item toPlexItem() {
            PlexClient.Item item = new PlexClient.Item();
            item.ratingKey = id;
            item.type = isEpisode() ? "episode" : "movie";
            item.title = title == null ? "" : title;
            item.showTitle = show == null ? "" : show;
            item.parentTitle = show == null ? "" : show;
            if (isEpisode()) {
                item.seasonIndex = season;
                item.episodeIndex = episode;
            }
            item.summary = overview == null ? "" : overview;
            item.thumb = thumb == null ? "" : thumb;
            item.year = year > 0 ? String.valueOf(year) : "";
            return item;
        }
    }

    /** A history entry for a JustWatch movie. Shows have no episode list, so they are skipped. */
    static Entry fromTitle(JustWatchClient.Title title) {
        if (title == null || title.isShow()) {
            return null;
        }
        Entry entry = new Entry();
        entry.id = title.id == null ? "" : title.id;
        entry.source = "";
        entry.type = "MOVIE";
        entry.title = title.title == null ? "" : title.title;
        entry.year = title.year;
        entry.posterUrl = title.posterUrl == null ? "" : title.posterUrl;
        entry.overview = title.overview == null ? "" : title.overview;
        entry.justWatchUrl = title.justWatchUrl == null ? "" : title.justWatchUrl;
        entry.watchedAt = System.currentTimeMillis();
        return entry;
    }

    /** A history entry for one episode of a JustWatch show, from TVmaze episode data. */
    static Entry fromEpisode(JustWatchClient.Title show, TvMaze.Episode episode) {
        if (show == null || episode == null) {
            return null;
        }
        return fromEpisode(show.id, show.title, show.year, show.posterUrl, show.justWatchUrl,
                show.overview, episode);
    }

    /** A history entry for one episode when the show details are saved values. */
    static Entry fromEpisode(String showId, String showName, int showYear, String posterUrl,
                             String justWatchUrl, String showOverview, TvMaze.Episode episode) {
        if (episode == null) {
            return null;
        }
        String showText = showName == null ? "" : showName.trim();
        if (showText.isEmpty()) {
            return null;
        }
        Entry entry = new Entry();
        entry.id = showId == null ? "" : showId;
        entry.source = "";
        entry.type = "EPISODE";
        entry.title = episode.title == null ? "" : episode.title;
        entry.show = showText;
        entry.season = episode.season;
        entry.episode = episode.number;
        entry.year = showYear;
        entry.posterUrl = posterUrl == null ? "" : posterUrl;
        entry.overview = episode.overview != null && !episode.overview.isEmpty()
                ? episode.overview : (showOverview == null ? "" : showOverview);
        entry.justWatchUrl = justWatchUrl == null ? "" : justWatchUrl;
        entry.watchedAt = System.currentTimeMillis();
        return entry;
    }

    /** A history entry for a Plex movie or episode. Shows and seasons are skipped. */
    static Entry fromPlex(PlexClient.Item item) {
        if (item == null || item.isShow() || item.ratingKey == null || item.ratingKey.isEmpty()) {
            return null;
        }
        Entry entry = new Entry();
        entry.id = item.ratingKey;
        entry.source = "plex";
        entry.type = item.isEpisode() ? "EPISODE" : "MOVIE";
        entry.title = item.title == null ? "" : item.title;
        entry.show = item.isEpisode() && item.showTitle != null ? item.showTitle : "";
        entry.showKey = item.isEpisode() && item.showKey != null ? item.showKey : "";
        entry.season = item.isEpisode() ? item.seasonIndex : -1;
        entry.episode = item.isEpisode() ? item.episodeIndex : -1;
        entry.year = parseYear(item.year);
        entry.thumb = item.thumb == null ? "" : item.thumb;
        entry.overview = item.summary == null ? "" : item.summary;
        entry.watchedAt = System.currentTimeMillis();
        if (entry.title.isEmpty() && entry.show.isEmpty()) {
            return null;
        }
        return entry;
    }

    private static int parseYear(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Saved history, newest first. */
    static List<Entry> load(SharedPreferences prefs) {
        List<Entry> list = new ArrayList<>();
        if (prefs == null) {
            return list;
        }
        String raw = prefs.getString(PREF_KEY, "");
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
                Entry entry = new Entry();
                entry.id = object.optString("id", "");
                entry.source = object.optString("source", "");
                entry.type = object.optString("type", "MOVIE");
                entry.title = object.optString("title", "");
                entry.show = object.optString("show", "");
                entry.server = object.optString("server", "");
                entry.showKey = object.optString("showKey", "");
                entry.season = object.optInt("season", -1);
                entry.episode = object.optInt("episode", -1);
                entry.year = object.optInt("year", 0);
                entry.posterUrl = object.optString("posterUrl", "");
                entry.thumb = object.optString("thumb", "");
                entry.overview = object.optString("overview", "");
                entry.justWatchUrl = object.optString("justWatchUrl", "");
                entry.watchedAt = object.optLong("watchedAt", 0L);
                if (!entry.title.isEmpty() || !entry.show.isEmpty()) {
                    list.add(entry);
                }
            }
        } catch (Exception ignored) {
            // Start with an empty history if the stored value is damaged.
        }
        Collections.sort(list, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return Long.compare(b.watchedAt, a.watchedAt);
            }
        });
        return list;
    }

    private static void save(SharedPreferences prefs, List<Entry> list) {
        JSONArray array = new JSONArray();
        for (Entry entry : list) {
            JSONObject object = new JSONObject();
            try {
                object.put("id", entry.id);
                object.put("source", entry.source);
                object.put("type", entry.type);
                object.put("title", entry.title);
                object.put("show", entry.show);
                object.put("server", entry.server);
                object.put("showKey", entry.showKey);
                object.put("season", entry.season);
                object.put("episode", entry.episode);
                object.put("year", entry.year);
                object.put("posterUrl", entry.posterUrl);
                object.put("thumb", entry.thumb);
                object.put("overview", entry.overview);
                object.put("justWatchUrl", entry.justWatchUrl);
                object.put("watchedAt", entry.watchedAt);
                array.put(object);
            } catch (Exception ignored) {
                // Skip an entry that cannot be written.
            }
        }
        prefs.edit().putString(PREF_KEY, array.toString()).apply();
    }

    static Entry find(SharedPreferences prefs, String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        for (Entry entry : load(prefs)) {
            if (entry.key().equals(key)) {
                return entry;
            }
        }
        return null;
    }

    static boolean isWatched(SharedPreferences prefs, Entry entry) {
        return entry != null && find(prefs, entry.key()) != null;
    }

    /**
     * Adds the entry to the top of the history, or moves it there when it is
     * already on the list. Keeps the newest entries up to the limit.
     */
    static boolean markWatched(SharedPreferences prefs, Entry entry) {
        if (prefs == null || entry == null) {
            return false;
        }
        String key = entry.key();
        if (key.isEmpty() || "plex:".equals(key)) {
            return false;
        }
        if (entry.watchedAt <= 0) {
            entry.watchedAt = System.currentTimeMillis();
        }
        List<Entry> list = load(prefs);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key().equals(key)) {
                list.remove(i);
            }
        }
        list.add(0, entry);
        while (list.size() > MAX_ENTRIES) {
            list.remove(list.size() - 1);
        }
        save(prefs, list);
        return true;
    }

    static void remove(SharedPreferences prefs, String key) {
        if (prefs == null || key == null || key.isEmpty()) {
            return;
        }
        List<Entry> list = load(prefs);
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key().equals(key)) {
                list.remove(i);
                changed = true;
            }
        }
        if (changed) {
            save(prefs, list);
        }
    }

    /** Date and time text for a history row, for example "Today, 7:30 PM". */
    static String whenText(long millis) {
        if (millis <= 0) {
            return "";
        }
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(millis);
        boolean sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR);
        int dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR);
        Date date = new Date(millis);
        String time = new SimpleDateFormat("h:mm a", Locale.getDefault()).format(date);
        if (sameYear && dayDiff == 0) {
            return "Today, " + time;
        }
        if (sameYear && dayDiff == 1) {
            return "Yesterday, " + time;
        }
        String pattern = sameYear ? "MMM d, h:mm a" : "MMM d, yyyy, h:mm a";
        return new SimpleDateFormat(pattern, Locale.getDefault()).format(date);
    }
}
