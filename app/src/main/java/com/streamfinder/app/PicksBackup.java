package com.streamfinder.app;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Saves and restores the user's picks in one JSON file: teams, favorite titles and
 * theaters, Watch list, marked services, region, lists sorts, hidden suggestions,
 * game reminders, watched history, team game alert settings, and Watch list
 * alert settings. Plex sign-in, Plex progress, and alert history stay on the
 * phone.
 */
final class PicksBackup {
    static final int FORMAT = 1;
    static final String[] KEYS = {
            "country",
            "fav_teams", "fav_titles", "favorite_titles", "fav_theaters",
            "watched_history",
            "my_services",
            "watch_sort", "watch_filter",
            "foryou_hidden", "foryou_watchable",
            "sports_my_services",
            "service_sort", "service_sort_dir", "service_sort_installed", "service_sort_plan",
            "recent",
            "game_reminders",
            "team_alerts_on",
            "show_alerts_on",
            "watch_alerts_on", "watch_alerts_country", "watch_alerts_language",
            "watch_alerts_free", "watch_alerts_pricedrop"
    };

    private PicksBackup() {}

    /** Returns the picks as pretty JSON text. */
    static String exportJson(SharedPreferences prefs) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "Field of Streams");
        root.put("format", FORMAT);
        JSONObject picks = new JSONObject();
        Map<String, ?> all = prefs.getAll();
        for (String key : KEYS) {
            Object value = all.get(key);
            if (value instanceof String || value instanceof Boolean) {
                picks.put(key, value);
            }
        }
        root.put("picks", picks);
        return root.toString(2);
    }

    /** Replaces the picks on this phone with the ones in the file. Returns the count restored. */
    static int restore(SharedPreferences prefs, String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject picks = root.optJSONObject("picks");
        if (picks == null) {
            throw new IllegalArgumentException("This file has no Field of Streams picks.");
        }
        Set<String> allowed = new HashSet<>(Arrays.asList(KEYS));
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : KEYS) {
            editor.remove(key);
        }
        int count = 0;
        Iterator<String> it = picks.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (!allowed.contains(key)) {
                continue;
            }
            Object value = picks.opt(key);
            if (value instanceof String) {
                editor.putString(key, (String) value);
                count++;
            } else if (value instanceof Boolean) {
                editor.putBoolean(key, (Boolean) value);
                count++;
            }
        }
        editor.apply();
        return count;
    }
}
