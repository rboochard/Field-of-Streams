package com.streamfinder.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Saves the last Sports scores and games on this phone so the Sports tab can
 * show them when the phone has no network. Data is kept in app-private storage.
 */
final class SportsCache {
    private SportsCache() {}

    private static final String DIR = "sports_cache";
    private static final int MAX_EVENTS = 300;
    private static final int MAX_MY_GAMES = 40;
    private static final Object LOCK = new Object();

    /** Saved events and the time they were saved, in phone time milliseconds. */
    static final class Saved {
        final List<SportsClient.Event> events = new ArrayList<>();
        long savedAt = 0L;

        boolean isEmpty() {
            return events.isEmpty();
        }
    }

    static void saveEvents(Context context, List<SportsClient.Event> events) {
        saveList(context, "events", events, MAX_EVENTS);
    }

    static Saved loadEvents(Context context) {
        return loadList(context, "events", MAX_EVENTS);
    }

    static void saveMyGames(Context context, String teamsKey, List<SportsClient.Event> games) {
        if (teamsKey == null || teamsKey.isEmpty() || games == null) {
            return;
        }
        // Keep recent final games when another screen saves the My teams list without them.
        Saved previous = loadMyGames(context, teamsKey);
        if (!previous.events.isEmpty()) {
            List<SportsClient.Event> merged = new ArrayList<>(games);
            Set<String> keys = new HashSet<>();
            for (SportsClient.Event event : games) {
                if (event != null) {
                    keys.add(event.leaguePath + ":" + event.id);
                }
            }
            for (SportsClient.Event old : previous.events) {
                if (old != null && old.isFinal() && old.finalSeenMillis > 0
                        && keys.add(old.leaguePath + ":" + old.id)) {
                    merged.add(old);
                }
            }
            games = merged;
        }
        saveList(context, "my_" + hashKey(teamsKey), games, MAX_MY_GAMES);
    }

    static Saved loadMyGames(Context context, String teamsKey) {
        if (teamsKey == null || teamsKey.isEmpty()) {
            return new Saved();
        }
        return loadList(context, "my_" + hashKey(teamsKey), MAX_MY_GAMES);
    }

    static void saveTeamGames(Context context, String leaguePath, String teamId,
                              List<SportsClient.Event> games) {
        if (leaguePath == null || leaguePath.isEmpty() || teamId == null || teamId.isEmpty()) {
            return;
        }
        saveList(context, "team_" + hashKey(leaguePath + "|" + teamId), games, MAX_EVENTS);
    }

    static Saved loadTeamGames(Context context, String leaguePath, String teamId) {
        if (leaguePath == null || leaguePath.isEmpty() || teamId == null || teamId.isEmpty()) {
            return new Saved();
        }
        return loadList(context, "team_" + hashKey(leaguePath + "|" + teamId), MAX_EVENTS);
    }

    private static void saveList(Context context, String name, List<SportsClient.Event> events, int limit) {
        if (context == null || name == null || name.isEmpty() || events == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONArray array = new JSONArray();
                int count = 0;
                for (SportsClient.Event event : events) {
                    if (event == null || count >= limit) {
                        continue;
                    }
                    array.put(encodeEvent(event));
                    count++;
                }
                JSONObject doc = new JSONObject();
                doc.put("name", name);
                doc.put("savedAt", System.currentTimeMillis());
                doc.put("events", array);
                write(context, name, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved scores next time.
            }
        }
    }

    private static Saved loadList(Context context, String name, int limit) {
        Saved saved = new Saved();
        if (context == null || name == null || name.isEmpty()) {
            return saved;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, name);
                if (doc == null) {
                    return saved;
                }
                saved.savedAt = doc.optLong("savedAt", 0L);
                JSONArray array = doc.optJSONArray("events");
                if (array != null) {
                    for (int i = 0; i < array.length() && saved.events.size() < limit; i++) {
                        SportsClient.Event event = decodeEvent(array.optJSONObject(i));
                        if (event != null) {
                            saved.events.add(event);
                        }
                    }
                }
            } catch (Exception ignored) {
                // A broken cache file just means no saved scores.
            }
        }
        return saved;
    }

    private static JSONObject encodeEvent(SportsClient.Event event) throws Exception {
        JSONObject object = new JSONObject();
        object.put("leagueLabel", event.leagueLabel);
        object.put("leaguePath", event.leaguePath);
        object.put("id", event.id);
        object.put("state", event.state);
        object.put("statusLabel", event.statusLabel);
        object.put("shortDetail", event.shortDetail);
        object.put("startMillis", event.startMillis);
        object.put("homeName", event.homeName);
        object.put("awayName", event.awayName);
        object.put("homeId", event.homeId);
        object.put("awayId", event.awayId);
        object.put("homeAbbr", event.homeAbbr);
        object.put("awayAbbr", event.awayAbbr);
        object.put("homeScore", event.homeScore);
        object.put("awayScore", event.awayScore);
        object.put("homeRecord", event.homeRecord);
        object.put("awayRecord", event.awayRecord);
        object.put("homeLogo", event.homeLogo);
        object.put("awayLogo", event.awayLogo);
        object.put("homeWinner", event.homeWinner);
        object.put("awayWinner", event.awayWinner);
        object.put("finalSeenMillis", event.finalSeenMillis);
        JSONArray broadcasts = new JSONArray();
        for (String label : event.broadcasts) {
            if (label != null && !label.isEmpty()) {
                broadcasts.put(label);
            }
        }
        object.put("broadcasts", broadcasts);
        JSONArray services = new JSONArray();
        for (ServiceCatalog.Service service : event.watchServices) {
            if (service != null && service.name != null && !service.name.isEmpty()) {
                services.put(service.name);
            }
        }
        object.put("watchServices", services);
        return object;
    }

    private static SportsClient.Event decodeEvent(JSONObject object) {
        if (object == null) {
            return null;
        }
        SportsClient.Event event = new SportsClient.Event();
        event.leagueLabel = object.optString("leagueLabel", "");
        event.leaguePath = object.optString("leaguePath", "");
        event.id = object.optString("id", "");
        event.state = object.optString("state", "pre");
        event.statusLabel = object.optString("statusLabel", "");
        event.shortDetail = object.optString("shortDetail", "");
        event.startMillis = object.optLong("startMillis", 0L);
        event.homeName = object.optString("homeName", "");
        event.awayName = object.optString("awayName", "");
        event.homeId = object.optString("homeId", "");
        event.awayId = object.optString("awayId", "");
        event.homeAbbr = object.optString("homeAbbr", "");
        event.awayAbbr = object.optString("awayAbbr", "");
        event.homeScore = object.optString("homeScore", "");
        event.awayScore = object.optString("awayScore", "");
        event.homeRecord = object.optString("homeRecord", "");
        event.awayRecord = object.optString("awayRecord", "");
        event.homeLogo = object.optString("homeLogo", "");
        event.awayLogo = object.optString("awayLogo", "");
        event.homeWinner = object.optBoolean("homeWinner", false);
        event.awayWinner = object.optBoolean("awayWinner", false);
        event.finalSeenMillis = object.optLong("finalSeenMillis", 0L);
        if (event.homeName.isEmpty() && event.awayName.isEmpty()) {
            return null;
        }
        JSONArray broadcasts = object.optJSONArray("broadcasts");
        if (broadcasts != null) {
            for (int i = 0; i < broadcasts.length(); i++) {
                String label = broadcasts.optString(i, "");
                if (!label.isEmpty() && !event.broadcasts.contains(label)) {
                    event.broadcasts.add(label);
                }
            }
        }
        JSONArray services = object.optJSONArray("watchServices");
        if (services != null) {
            for (int i = 0; i < services.length(); i++) {
                String name = services.optString(i, "");
                ServiceCatalog.Service service = serviceByName(name);
                if (service == null) {
                    continue;
                }
                boolean exists = false;
                for (ServiceCatalog.Service added : event.watchServices) {
                    if (added.name.equals(service.name)) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    event.watchServices.add(service);
                }
            }
        }
        return event;
    }

    private static ServiceCatalog.Service serviceByName(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (ServiceCatalog.Service service : ServiceCatalog.SERVICES) {
            if (name.equals(service.name)) {
                return service;
            }
        }
        return null;
    }

    private static String hashKey(String key) {
        return Integer.toHexString(key.hashCode());
    }

    private static File cacheDir(Context context) {
        File dir = new File(context.getApplicationContext().getFilesDir(), DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static File fileFor(Context context, String name) {
        return new File(cacheDir(context), name + ".json");
    }

    private static JSONObject read(Context context, String name) throws Exception {
        File source = fileFor(context, name);
        if (!source.exists()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(source), StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                text.append(buffer, 0, count);
            }
        }
        try {
            JSONObject doc = new JSONObject(text.toString());
            return name.equals(doc.optString("name", "")) ? doc : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void write(Context context, String name, JSONObject doc) throws Exception {
        File target = fileFor(context, name);
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            writer.write(doc.toString());
        }
        if (!temp.renameTo(target)) {
            target.delete();
            if (!temp.renameTo(target)) {
                temp.delete();
            }
        }
    }
}
