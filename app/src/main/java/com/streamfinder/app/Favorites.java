package com.streamfinder.app;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Saves favorite sports teams, the Watch list, favorite movies and shows, and theaters on the phone. */
public final class Favorites {
    private Favorites() {}

    private static final String PREF_TEAMS = "fav_teams";
    private static final String PREF_TITLES = "fav_titles";
    private static final String PREF_FAVORITE_TITLES = "favorite_titles";
    private static final String PREF_THEATERS = "fav_theaters";

    public static final class Team {
        public String id = "";
        public String name = "";
        public String abbreviation = "";
        public String logo = "";
        public String leagueLabel = "";
        public String leaguePath = "";

        public String key() {
            return leaguePath + ":" + id;
        }
    }

    public static final class Theater {
        public String name = "";
        public String url = "";

        public String key() {
            return ServiceCatalog.theaterKey("", name);
        }
    }

    public static final class Title {
        public String id = "";
        public String type = "";
        public String title = "";
        public int year = 0;
        public String posterUrl = "";
        public String overview = "";
        public String justWatchUrl = "";
        /** Empty for a JustWatch title, "plex" for an item on the user's Plex server. */
        public String source = "";
        /** Plex poster path. It needs the Plex token, so it is not a plain URL. */
        public String thumb = "";

        public String key() {
            String base = id.isEmpty() ? (title + "|" + year).toLowerCase(Locale.US) : id;
            return isPlex() ? "plex:" + base : base;
        }

        public boolean isShow() {
            return "SHOW".equals(type);
        }

        public boolean isEpisode() {
            return "EPISODE".equals(type);
        }

        public boolean isPlex() {
            return "plex".equals(source);
        }

        /** Rebuilds the Plex item this entry points to, for opening in the Plex tab. */
        public PlexClient.Item toPlexItem() {
            PlexClient.Item item = new PlexClient.Item();
            item.ratingKey = id;
            item.type = isEpisode() ? "episode" : (isShow() ? "show" : "movie");
            item.title = title;
            item.summary = overview;
            item.thumb = thumb;
            item.year = year > 0 ? String.valueOf(year) : "";
            return item;
        }

        public JustWatchClient.Title toTitle() {
            JustWatchClient.Title title = new JustWatchClient.Title();
            title.id = id;
            title.type = type;
            title.title = this.title;
            title.year = year;
            title.posterUrl = posterUrl;
            title.overview = overview;
            title.justWatchUrl = justWatchUrl;
            return title;
        }
    }

    public static String teamKey(SportsClient.Team team) {
        return team == null ? "" : team.leaguePath + ":" + team.id;
    }

    public static String teamKey(Team team) {
        return team == null ? "" : team.key();
    }

    public static List<Team> loadTeams(SharedPreferences prefs) {
        List<Team> teams = new ArrayList<>();
        String raw = prefs.getString(PREF_TEAMS, "");
        if (raw.isEmpty()) {
            return teams;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                Team team = new Team();
                team.id = object.optString("id", "");
                team.name = object.optString("name", "");
                team.abbreviation = object.optString("abbreviation", "");
                team.logo = object.optString("logo", "");
                team.leagueLabel = object.optString("leagueLabel", "");
                team.leaguePath = object.optString("leaguePath", "");
                if (!team.id.isEmpty() && !team.name.isEmpty()) {
                    teams.add(team);
                }
            }
        } catch (JSONException ignored) {
            // Start with an empty list if the stored value is damaged.
        }
        return teams;
    }

    public static void saveTeams(SharedPreferences prefs, List<Team> teams) {
        JSONArray array = new JSONArray();
        for (Team team : teams) {
            JSONObject object = new JSONObject();
            try {
                object.put("id", team.id);
                object.put("name", team.name);
                object.put("abbreviation", team.abbreviation);
                object.put("logo", team.logo);
                object.put("leagueLabel", team.leagueLabel);
                object.put("leaguePath", team.leaguePath);
                array.put(object);
            } catch (JSONException ignored) {
                // Skip an item that cannot be written.
            }
        }
        prefs.edit().putString(PREF_TEAMS, array.toString()).apply();
    }

    public static boolean isTeamFavorite(SharedPreferences prefs, SportsClient.Team team) {
        String key = teamKey(team);
        for (Team saved : loadTeams(prefs)) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    public static void toggleTeam(SharedPreferences prefs, SportsClient.Team team) {
        if (team == null) {
            return;
        }
        String key = teamKey(team);
        List<Team> teams = loadTeams(prefs);
        for (int i = teams.size() - 1; i >= 0; i--) {
            if (teams.get(i).key().equals(key)) {
                teams.remove(i);
                saveTeams(prefs, teams);
                return;
            }
        }
        Team saved = new Team();
        saved.id = team.id;
        saved.name = team.name;
        saved.abbreviation = team.abbreviation;
        saved.logo = team.logo;
        saved.leagueLabel = team.leagueLabel;
        saved.leaguePath = team.leaguePath;
        teams.add(saved);
        saveTeams(prefs, teams);
    }

    public static void removeTeam(SharedPreferences prefs, Team team) {
        if (team == null) {
            return;
        }
        String key = team.key();
        List<Team> teams = loadTeams(prefs);
        for (int i = teams.size() - 1; i >= 0; i--) {
            if (teams.get(i).key().equals(key)) {
                teams.remove(i);
            }
        }
        saveTeams(prefs, teams);
    }

    public static List<Title> loadWatchList(SharedPreferences prefs) {
        return loadTitleList(prefs, PREF_TITLES);
    }

    public static List<Title> loadFavoriteTitles(SharedPreferences prefs) {
        return loadTitleList(prefs, PREF_FAVORITE_TITLES);
    }

    private static List<Title> loadTitleList(SharedPreferences prefs, String key) {
        List<Title> titles = new ArrayList<>();
        String raw = prefs.getString(key, "");
        if (raw.isEmpty()) {
            return titles;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                Title title = new Title();
                title.id = object.optString("id", "");
                title.type = object.optString("type", "");
                title.title = object.optString("title", "");
                title.year = object.optInt("year", 0);
                title.posterUrl = object.optString("posterUrl", "");
                title.overview = object.optString("overview", "");
                title.justWatchUrl = object.optString("justWatchUrl", "");
                title.source = object.optString("source", "");
                title.thumb = object.optString("thumb", "");
                if (!title.title.isEmpty()) {
                    titles.add(title);
                }
            }
        } catch (JSONException ignored) {
            // Start with an empty list if the stored value is damaged.
        }
        return titles;
    }

    public static void saveWatchList(SharedPreferences prefs, List<Title> titles) {
        saveTitleList(prefs, PREF_TITLES, titles);
    }

    public static void saveFavoriteTitles(SharedPreferences prefs, List<Title> titles) {
        saveTitleList(prefs, PREF_FAVORITE_TITLES, titles);
    }

    private static void saveTitleList(SharedPreferences prefs, String key, List<Title> titles) {
        JSONArray array = new JSONArray();
        for (Title title : titles) {
            JSONObject object = new JSONObject();
            try {
                object.put("id", title.id);
                object.put("type", title.type);
                object.put("title", title.title);
                object.put("year", title.year);
                object.put("posterUrl", title.posterUrl);
                object.put("overview", title.overview);
                object.put("justWatchUrl", title.justWatchUrl);
                object.put("source", title.source);
                object.put("thumb", title.thumb);
                array.put(object);
            } catch (JSONException ignored) {
                // Skip an item that cannot be written.
            }
        }
        prefs.edit().putString(key, array.toString()).apply();
    }

    /** True when the streaming title is on the Watch list. */
    public static boolean isOnWatchList(SharedPreferences prefs, JustWatchClient.Title title) {
        if (title == null) {
            return false;
        }
        String key = keyFor(title.id, title.title, title.year);
        for (Title saved : loadWatchList(prefs)) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the title is now on the Watch list, false when it was removed. */
    public static boolean toggleWatchTitle(SharedPreferences prefs, JustWatchClient.Title title) {
        if (title == null) {
            return false;
        }
        String key = keyFor(title.id, title.title, title.year);
        List<Title> titles = loadWatchList(prefs);
        for (int i = titles.size() - 1; i >= 0; i--) {
            if (titles.get(i).key().equals(key)) {
                titles.remove(i);
                saveWatchList(prefs, titles);
                return false;
            }
        }
        Title saved = new Title();
        saved.id = title.id;
        saved.type = title.type;
        saved.title = title.title;
        saved.year = title.year;
        saved.posterUrl = title.posterUrl;
        saved.overview = title.overview;
        saved.justWatchUrl = title.justWatchUrl;
        titles.add(saved);
        saveWatchList(prefs, titles);
        return true;
    }

    /** True when the streaming title is saved as a favorite movie or show. */
    public static boolean isFavoriteTitle(SharedPreferences prefs, JustWatchClient.Title title) {
        if (title == null) {
            return false;
        }
        String key = keyFor(title.id, title.title, title.year);
        for (Title saved : loadFavoriteTitles(prefs)) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the title is now a favorite, false when it was removed. */
    public static boolean toggleFavoriteTitle(SharedPreferences prefs, JustWatchClient.Title title) {
        if (title == null) {
            return false;
        }
        String key = keyFor(title.id, title.title, title.year);
        List<Title> titles = loadFavoriteTitles(prefs);
        for (int i = titles.size() - 1; i >= 0; i--) {
            if (titles.get(i).key().equals(key)) {
                titles.remove(i);
                saveFavoriteTitles(prefs, titles);
                return false;
            }
        }
        Title saved = new Title();
        saved.id = title.id;
        saved.type = title.type;
        saved.title = title.title;
        saved.year = title.year;
        saved.posterUrl = title.posterUrl;
        saved.overview = title.overview;
        saved.justWatchUrl = title.justWatchUrl;
        titles.add(saved);
        saveFavoriteTitles(prefs, titles);
        return true;
    }

    public static void removeFavoriteTitle(SharedPreferences prefs, Title title) {
        if (title == null) {
            return;
        }
        String key = title.key();
        List<Title> titles = loadFavoriteTitles(prefs);
        for (int i = titles.size() - 1; i >= 0; i--) {
            if (titles.get(i).key().equals(key)) {
                titles.remove(i);
            }
        }
        saveFavoriteTitles(prefs, titles);
    }

    /** Builds a Watch list entry from an item on the user's Plex server. */
    public static Title plexTitle(PlexClient.Item item) {
        Title saved = new Title();
        saved.source = "plex";
        saved.id = item.ratingKey == null ? "" : item.ratingKey;
        saved.type = item.isEpisode() ? "EPISODE" : (item.isShow() ? "SHOW" : "MOVIE");
        saved.title = item.isEpisode() ? item.playableTitle() : item.title;
        saved.year = parseYear(item.year);
        saved.overview = item.summary == null ? "" : item.summary;
        saved.thumb = item.thumb == null ? "" : item.thumb;
        return saved;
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

    public static boolean isPlexOnWatchList(SharedPreferences prefs, PlexClient.Item item) {
        if (item == null || item.ratingKey == null || item.ratingKey.isEmpty()) {
            return false;
        }
        String key = plexTitle(item).key();
        for (Title saved : loadWatchList(prefs)) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the Plex item is now on the Watch list, false when it was removed. */
    public static boolean togglePlexWatchTitle(SharedPreferences prefs, PlexClient.Item item) {
        if (item == null || item.ratingKey == null || item.ratingKey.isEmpty()) {
            return false;
        }
        Title saved = plexTitle(item);
        String key = saved.key();
        List<Title> titles = loadWatchList(prefs);
        for (int i = titles.size() - 1; i >= 0; i--) {
            if (titles.get(i).key().equals(key)) {
                titles.remove(i);
                saveWatchList(prefs, titles);
                return false;
            }
        }
        titles.add(saved);
        saveWatchList(prefs, titles);
        return true;
    }

    public static void removeFromWatchList(SharedPreferences prefs, Title title) {
        if (title == null) {
            return;
        }
        String key = title.key();
        List<Title> titles = loadWatchList(prefs);
        for (int i = titles.size() - 1; i >= 0; i--) {
            if (titles.get(i).key().equals(key)) {
                titles.remove(i);
            }
        }
        saveWatchList(prefs, titles);
    }

    public static List<Theater> loadTheaters(SharedPreferences prefs) {
        List<Theater> theaters = new ArrayList<>();
        String raw = prefs.getString(PREF_THEATERS, "");
        if (raw.isEmpty()) {
            return theaters;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                Theater theater = new Theater();
                Object item = array.opt(i);
                if (item instanceof JSONObject) {
                    JSONObject object = (JSONObject) item;
                    theater.name = object.optString("name", "").trim();
                    theater.url = object.optString("url", "").trim();
                } else if (item != null) {
                    theater.name = String.valueOf(item).trim();
                }
                if (theater.name.isEmpty()) {
                    continue;
                }
                boolean duplicate = false;
                for (Theater saved : theaters) {
                    if (saved.key().equals(theater.key())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    theaters.add(theater);
                }
            }
        } catch (JSONException ignored) {
            // Start with an empty list if the stored value is damaged.
        }
        return theaters;
    }

    public static void saveTheaters(SharedPreferences prefs, List<Theater> theaters) {
        JSONArray array = new JSONArray();
        for (Theater theater : theaters) {
            if (theater == null || theater.name == null || theater.name.trim().isEmpty()) {
                continue;
            }
            JSONObject object = new JSONObject();
            try {
                object.put("name", theater.name.trim());
                object.put("url", theater.url == null ? "" : theater.url.trim());
                array.put(object);
            } catch (JSONException ignored) {
                // Skip an item that cannot be written.
            }
        }
        prefs.edit().putString(PREF_THEATERS, array.toString()).apply();
    }

    public static boolean isTheaterFavorite(SharedPreferences prefs, String tech, String name) {
        String key = ServiceCatalog.theaterKey(tech, name);
        for (Theater saved : loadTheaters(prefs)) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the theater is now a favorite, false when it was removed. */
    public static boolean toggleTheater(SharedPreferences prefs, String name, String url) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        String wantedName = name.trim();
        String wantedKey = ServiceCatalog.theaterKey("", wantedName);
        List<Theater> theaters = loadTheaters(prefs);
        for (int i = theaters.size() - 1; i >= 0; i--) {
            if (theaters.get(i).key().equals(wantedKey)) {
                theaters.remove(i);
                saveTheaters(prefs, theaters);
                return false;
            }
        }
        Theater theater = new Theater();
        theater.name = wantedName;
        theater.url = url == null ? "" : url.trim();
        theaters.add(theater);
        saveTheaters(prefs, theaters);
        return true;
    }

    private static String keyFor(String id, String title, int year) {
        if (id != null && !id.isEmpty()) {
            return id;
        }
        return ((title == null ? "" : title) + "|" + year).toLowerCase(Locale.US);
    }
}
