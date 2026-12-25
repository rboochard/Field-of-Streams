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
import java.util.List;

/**
 * Saves the last Plex library list, library items, and show episodes on the
 * phone so the Plex screen can show them when the server cannot be reached.
 * Data is kept in one JSON file per server in app-private storage.
 */
final class PlexCache {
    private PlexCache() {}

    private static final int MAX_ITEMS = 120;
    private static final int MAX_EPISODES = 400;
    private static final int MAX_SHOWS = 8;
    private static final int MAX_SECTIONS = 24;
    private static final Object LOCK = new Object();

    static void saveLibraries(Context context, String serverKey, List<PlexClient.Library> libraries) {
        if (context == null || serverKey == null || serverKey.isEmpty() || libraries == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONArray array = new JSONArray();
                for (PlexClient.Library library : libraries) {
                    if (library == null || library.key.isEmpty()) {
                        continue;
                    }
                    JSONObject object = new JSONObject();
                    object.put("key", library.key);
                    object.put("title", library.title);
                    object.put("type", library.type);
                    array.put(object);
                }
                doc.put("libraries", array);
                write(context, serverKey, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved list next time.
            }
        }
    }

    static List<PlexClient.Library> loadLibraries(Context context, String serverKey) {
        List<PlexClient.Library> result = new ArrayList<>();
        if (context == null || serverKey == null || serverKey.isEmpty()) {
            return result;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONArray array = doc.optJSONArray("libraries");
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject object = array.optJSONObject(i);
                        if (object == null) {
                            continue;
                        }
                        PlexClient.Library library = new PlexClient.Library();
                        library.key = object.optString("key", "");
                        library.title = object.optString("title", "Library");
                        library.type = object.optString("type", "");
                        if (!library.key.isEmpty()) {
                            result.add(library);
                        }
                    }
                }
            } catch (Exception ignored) {
                // A broken cache file just means no saved list.
            }
        }
        return result;
    }

    static void saveSection(Context context, String serverKey, String sectionKey,
                            List<PlexClient.Item> items) {
        if (context == null || serverKey == null || serverKey.isEmpty()
                || sectionKey == null || sectionKey.isEmpty() || items == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONObject sections = doc.optJSONObject("sections");
                if (sections == null) {
                    sections = new JSONObject();
                }
                if (!sections.has(sectionKey) && sections.length() >= MAX_SECTIONS) {
                    sections.remove(sections.keys().next());
                }
                sections.put(sectionKey, encodeItems(items, MAX_ITEMS));
                doc.put("sections", sections);
                write(context, serverKey, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved items next time.
            }
        }
    }

    /** Returns the saved first page of a library, or null when none was saved. */
    static PlexClient.Page loadSection(Context context, String serverKey, String sectionKey) {
        if (context == null || serverKey == null || serverKey.isEmpty()
                || sectionKey == null || sectionKey.isEmpty()) {
            return null;
        }
        PlexClient.Page page = null;
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONObject sections = doc.optJSONObject("sections");
                JSONArray array = sections == null ? null : sections.optJSONArray(sectionKey);
                if (array != null && array.length() > 0) {
                    page = new PlexClient.Page();
                    decodeItems(array, page.items, -1);
                    page.totalSize = page.items.size();
                    if (page.items.isEmpty()) {
                        page = null;
                    }
                }
            } catch (Exception ignored) {
                // A broken cache file just means no saved items.
            }
        }
        return page;
    }

    static void saveEpisodes(Context context, String serverKey, String showKey,
                             List<PlexClient.Item> episodes) {
        if (context == null || serverKey == null || serverKey.isEmpty()
                || showKey == null || showKey.isEmpty() || episodes == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONObject shows = doc.optJSONObject("episodes");
                if (shows == null) {
                    shows = new JSONObject();
                }
                if (!shows.has(showKey) && shows.length() >= MAX_SHOWS) {
                    shows.remove(shows.keys().next());
                }
                shows.put(showKey, encodeItems(episodes, MAX_EPISODES));
                doc.put("episodes", shows);
                write(context, serverKey, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved episodes next time.
            }
        }
    }

    static List<PlexClient.Item> loadEpisodes(Context context, String serverKey, String showKey) {
        List<PlexClient.Item> result = new ArrayList<>();
        if (context == null || serverKey == null || serverKey.isEmpty()
                || showKey == null || showKey.isEmpty()) {
            return result;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context, serverKey);
                JSONObject shows = doc.optJSONObject("episodes");
                JSONArray array = shows == null ? null : shows.optJSONArray(showKey);
                if (array != null) {
                    decodeItems(array, result, -1);
                }
            } catch (Exception ignored) {
                // A broken cache file just means no saved episodes.
            }
        }
        return result;
    }

    /** Removes all saved Plex data from this phone. */
    static void clear(Context context) {
        if (context == null) {
            return;
        }
        synchronized (LOCK) {
            File[] files = cacheDir(context).listFiles();
            if (files != null) {
                for (File file : files) {
                    file.delete();
                }
            }
        }
    }

    private static JSONArray encodeItems(List<PlexClient.Item> items, int limit) {
        JSONArray array = new JSONArray();
        int count = Math.min(items.size(), limit);
        for (int i = 0; i < count; i++) {
            PlexClient.Item item = items.get(i);
            if (item == null || item.ratingKey.isEmpty()) {
                continue;
            }
            JSONObject object = new JSONObject();
            try {
                object.put("ratingKey", item.ratingKey);
                object.put("key", item.key);
                object.put("type", item.type);
                object.put("title", item.title);
                object.put("showTitle", item.showTitle);
                object.put("parentTitle", item.parentTitle);
                object.put("summary", item.summary);
                object.put("thumb", item.thumb);
                object.put("art", item.art);
                object.put("year", item.year);
                object.put("seasonIndex", item.seasonIndex);
                object.put("episodeIndex", item.episodeIndex);
                object.put("durationMs", item.durationMs);
                object.put("addedAt", item.addedAt);
                object.put("viewCount", item.viewCount);
                object.put("viewOffsetMs", item.viewOffsetMs);
                object.put("lastViewedAt", item.lastViewedAt);
                JSONArray parts = new JSONArray();
                for (PlexClient.Part part : item.parts) {
                    JSONObject raw = new JSONObject();
                    raw.put("key", part.key);
                    raw.put("container", part.container);
                    raw.put("videoCodec", part.videoCodec);
                    raw.put("audioCodec", part.audioCodec);
                    raw.put("durationMs", part.durationMs);
                    parts.put(raw);
                }
                object.put("parts", parts);
            } catch (Exception ignored) {
                // Skip a field that cannot be written.
            }
            array.put(object);
        }
        return array;
    }

    private static void decodeItems(JSONArray array, List<PlexClient.Item> out, int limit) {
        for (int i = 0; i < array.length(); i++) {
            if (limit >= 0 && out.size() >= limit) {
                return;
            }
            PlexClient.Item item = decodeItem(array.optJSONObject(i));
            if (item != null) {
                out.add(item);
            }
        }
    }

    private static PlexClient.Item decodeItem(JSONObject object) {
        if (object == null) {
            return null;
        }
        PlexClient.Item item = new PlexClient.Item();
        item.ratingKey = object.optString("ratingKey", "");
        if (item.ratingKey.isEmpty()) {
            return null;
        }
        item.key = object.optString("key", "");
        item.type = object.optString("type", "");
        item.title = object.optString("title", "");
        item.showTitle = object.optString("showTitle", "");
        item.parentTitle = object.optString("parentTitle", "");
        item.summary = object.optString("summary", "");
        item.thumb = object.optString("thumb", "");
        item.art = object.optString("art", "");
        item.year = object.optString("year", "");
        item.seasonIndex = object.optInt("seasonIndex", -1);
        item.episodeIndex = object.optInt("episodeIndex", -1);
        item.durationMs = object.optLong("durationMs", 0L);
        item.addedAt = object.optLong("addedAt", 0L);
        item.viewCount = object.optInt("viewCount", 0);
        item.viewOffsetMs = object.optLong("viewOffsetMs", 0L);
        item.lastViewedAt = object.optLong("lastViewedAt", 0L);
        JSONArray parts = object.optJSONArray("parts");
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject raw = parts.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                PlexClient.Part part = new PlexClient.Part();
                part.key = raw.optString("key", "");
                part.container = raw.optString("container", "");
                part.videoCodec = raw.optString("videoCodec", "");
                part.audioCodec = raw.optString("audioCodec", "");
                part.durationMs = raw.optLong("durationMs", 0L);
                if (!part.key.isEmpty()) {
                    item.parts.add(part);
                }
            }
        }
        return item;
    }

    private static File cacheDir(Context context) {
        File dir = new File(context.getFilesDir(), "plex_cache");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static File fileFor(Context context, String serverKey) {
        return new File(cacheDir(context), Integer.toHexString(serverKey.hashCode()) + ".json");
    }

    private static JSONObject read(Context context, String serverKey) throws Exception {
        JSONObject empty = new JSONObject();
        empty.put("server", serverKey);
        File source = fileFor(context, serverKey);
        if (!source.exists()) {
            return empty;
        }
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(source), StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                text.append(buffer, 0, count);
            }
        } catch (Exception e) {
            return empty;
        }
        try {
            JSONObject doc = new JSONObject(text.toString());
            return serverKey.equals(doc.optString("server", "")) ? doc : empty;
        } catch (Exception e) {
            return empty;
        }
    }

    private static void write(Context context, String serverKey, JSONObject doc) throws Exception {
        doc.put("server", serverKey);
        File target = fileFor(context, serverKey);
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
