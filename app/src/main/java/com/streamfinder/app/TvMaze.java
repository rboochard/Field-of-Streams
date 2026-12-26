package com.streamfinder.app;

import android.content.SharedPreferences;
import android.text.Html;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads TV show episode lists and air dates from TVmaze's free public API
 * (no account or key). The app uses it to track the next episode to watch and
 * to send new episode alerts. Results stay on the phone for a short time.
 */
final class TvMaze {
    private static final String BASE = "https://api.tvmaze.com";
    private static final String USER_AGENT = "FieldOfStreams/1.48 (Android)";
    private static final String PREF_ID_PREFIX = "tvmaze_id_";
    private static final String PREF_EPS_PREFIX = "tvmaze_eps_";
    private static final long CACHE_MS = 12L * 60 * 60 * 1000;

    private TvMaze() {}

    static final class Episode {
        public int season = 0;
        public int number = 0;
        public String title = "";
        public String airdate = "";
        public String overview = "";
        public String image = "";

        public String code() {
            return String.format(java.util.Locale.US, "S%02dE%02d", Math.max(season, 0), Math.max(number, 0));
        }
    }

    static final class Show {
        public int id = 0;
        public String name = "";
        public int year = 0;
    }

    private static String idKey(String title, int year) {
        // The year keeps two shows with the same name apart, for example a remake.
        return PREF_ID_PREFIX + (title == null ? "" : title.trim().toLowerCase(java.util.Locale.US))
                + "|" + year;
    }

    /** Saved TVmaze show id for a show title and year, or 0 when none is saved. */
    static int cachedShowId(SharedPreferences prefs, String title, int year) {
        if (prefs == null || title == null || title.trim().isEmpty()) {
            return 0;
        }
        return prefs.getInt(idKey(title, year), 0);
    }

    /** Finds the TVmaze show for a title. Uses the saved id when there is one. */
    static Show findShow(SharedPreferences prefs, String title, int year) throws IOException {
        if (title == null || title.trim().isEmpty()) {
            throw new IOException("No show title.");
        }
        int saved = cachedShowId(prefs, title, year);
        if (saved > 0) {
            Show show = new Show();
            show.id = saved;
            show.name = title;
            show.year = year;
            return show;
        }
        String url = BASE + "/search/shows?q=" + URLEncoder.encode(title.trim(), "UTF-8");
        String text = get(url);
        Show best = null;
        Show partial = null;
        Show exact = null;
        Show exactYear = null;
        try {
            JSONArray array = new JSONArray(text);
            String wanted = title.trim().toLowerCase(java.util.Locale.US);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                JSONObject showJson = item != null ? item.optJSONObject("show") : null;
                if (showJson == null) {
                    continue;
                }
                Show candidate = new Show();
                candidate.id = showJson.optInt("id", 0);
                candidate.name = showJson.optString("name", "");
                String premiered = showJson.optString("premiered", "");
                candidate.year = yearOf(premiered);
                if (candidate.id <= 0) {
                    continue;
                }
                String found = candidate.name.trim().toLowerCase(java.util.Locale.US);
                boolean nameMatch = found.equals(wanted);
                if (nameMatch) {
                    boolean yearMatch = year <= 0 || candidate.year == year
                            || Math.abs(candidate.year - year) <= 1;
                    if (yearMatch && exactYear == null) {
                        exactYear = candidate;
                    }
                    if (exact == null) {
                        exact = candidate;
                    }
                } else if (partial == null && !found.isEmpty() && !wanted.isEmpty()
                        && (found.contains(wanted) || wanted.contains(found))) {
                    // For example "The Office" and "The Office (US)".
                    partial = candidate;
                }
                if (best == null && year > 0 && candidate.year == year && nameMatch) {
                    best = candidate;
                }
            }
        } catch (Exception e) {
            throw new IOException("TVmaze sent an unexpected response.", e);
        }
        // Only use a result whose name matches or nearly matches, so a wrong show is not tracked.
        Show chosen = exactYear != null ? exactYear
                : (exact != null ? exact : (best != null ? best : partial));
        if (chosen == null) {
            throw new IOException("Show not found on TVmaze.");
        }
        if (prefs != null) {
            prefs.edit().putInt(idKey(title, year), chosen.id).apply();
        }
        return chosen;
    }

    /** Episodes for a TVmaze show. Uses the saved list while it is fresh, and when the network fails. */
    static List<Episode> episodes(SharedPreferences prefs, int showId) throws IOException {
        List<Episode> saved = cachedEpisodes(prefs, showId);
        if (saved != null && prefs != null) {
            long at = prefs.getLong(PREF_EPS_PREFIX + showId + "_at", 0L);
            if (at > 0 && System.currentTimeMillis() - at < CACHE_MS) {
                return saved;
            }
        }
        try {
            String text = get(BASE + "/shows/" + showId + "/episodes");
            List<Episode> list = parseEpisodes(text);
            if (prefs != null) {
                prefs.edit()
                        .putString(PREF_EPS_PREFIX + showId, episodesJson(list))
                        .putLong(PREF_EPS_PREFIX + showId + "_at", System.currentTimeMillis())
                        .apply();
            }
            return list;
        } catch (IOException e) {
            if (saved != null) {
                return saved;
            }
            throw e;
        }
    }

    /** Saved episodes for a TVmaze show, without using the network. Null when none are saved. */
    static List<Episode> cachedEpisodes(SharedPreferences prefs, int showId) {
        if (prefs == null || showId <= 0) {
            return null;
        }
        String raw = prefs.getString(PREF_EPS_PREFIX + showId, "");
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return parseEpisodes(raw);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Finds the next episode to watch after the last watched episode. Specials
     * (season 0) are skipped. Returns null when every episode is watched.
     */
    static Episode nextEpisode(List<Episode> episodes, int lastSeason, int lastNumber, boolean hasWatched) {
        Episode best = null;
        if (episodes == null) {
            return null;
        }
        for (Episode ep : episodes) {
            if (ep == null || ep.season <= 0 || ep.number <= 0) {
                continue;
            }
            boolean afterLast = !hasWatched
                    || ep.season > lastSeason
                    || (ep.season == lastSeason && ep.number > lastNumber);
            if (!afterLast) {
                continue;
            }
            if (best == null || ep.season < best.season
                    || (ep.season == best.season && ep.number < best.number)) {
                best = ep;
            }
        }
        return best;
    }

    private static List<Episode> parseEpisodes(String text) throws IOException {
        List<Episode> list = new ArrayList<>();
        JSONArray array;
        try {
            array = new JSONArray(text);
        } catch (Exception e) {
            throw new IOException("TVmaze sent an unexpected response.", e);
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject object = array.optJSONObject(i);
            if (object == null) {
                continue;
            }
            Episode ep = new Episode();
            ep.season = object.optInt("season", 0);
            ep.number = object.optInt("number", 0);
            ep.title = clean(object.optString("name", ""));
            ep.airdate = object.optString("airdate", "");
            ep.overview = clean(object.optString("summary", ""));
            JSONObject image = object.optJSONObject("image");
            if (image != null) {
                String medium = image.optString("medium", "");
                String original = image.optString("original", "");
                ep.image = medium.isEmpty() ? original : medium;
            }
            list.add(ep);
        }
        return list;
    }

    private static String episodesJson(List<Episode> list) {
        JSONArray array = new JSONArray();
        for (Episode ep : list) {
            JSONObject object = new JSONObject();
            try {
                object.put("season", ep.season);
                object.put("number", ep.number);
                object.put("name", ep.title);
                object.put("airdate", ep.airdate);
                object.put("summary", ep.overview);
                JSONObject image = new JSONObject();
                image.put("medium", ep.image);
                object.put("image", image);
                array.put(object);
            } catch (Exception ignored) {
                // Skip an episode that cannot be written.
            }
        }
        return array.toString();
    }

    private static String clean(String raw) {
        if (raw == null || raw.isEmpty() || "null".equals(raw)) {
            return "";
        }
        if (raw.indexOf('<') >= 0 || raw.indexOf('&') >= 0) {
            try {
                return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim();
            } catch (Exception ignored) {
                // Use the plain value.
            }
        }
        return raw.trim();
    }

    private static int yearOf(String date) {
        if (date == null || date.length() < 4) {
            return 0;
        }
        try {
            return Integer.parseInt(date.substring(0, 4));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String get(String urlText) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlText).openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(16000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new IOException("TVmaze returned HTTP " + code + ".");
            }
            if (text.isEmpty()) {
                throw new IOException("TVmaze returned an empty response.");
            }
            return text;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                builder.append(buffer, 0, count);
            }
        }
        return builder.toString();
    }
}
