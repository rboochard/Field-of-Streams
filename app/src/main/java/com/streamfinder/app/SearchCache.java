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
import java.util.Locale;

/**
 * Saves the last JustWatch results on the phone so the Search tab can show
 * them when the phone has no network: popular movies and shows per region,
 * the In theaters list, and recent search results per query.
 * Data is kept in one JSON file in app-private storage.
 */
final class SearchCache {
    private SearchCache() {}

    private static final int MAX_COUNTRIES = 8;
    private static final int MAX_SEARCHES = 20;
    private static final Object LOCK = new Object();

    /** Saves the popular list for a region. Pass "MOVIE" or "SHOW". */
    static void savePopular(Context context, String country, String objectType,
                            List<JustWatchClient.Title> titles) {
        if (context == null || country == null || country.isEmpty() || titles == null
                || titles.isEmpty()) {
            return;
        }
        String key = "SHOW".equals(objectType) ? "shows" : "movies";
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context);
                JSONObject regions = regions(doc);
                JSONObject region = region(regions, country);
                region.put(key, encodeTitles(titles));
                doc.put("countries", regions);
                write(context, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved list next time.
            }
        }
    }

    /** Returns the saved popular list for a region, or null when none was saved. */
    static List<JustWatchClient.Title> loadPopular(Context context, String country,
                                                   String objectType) {
        if (context == null || country == null || country.isEmpty()) {
            return null;
        }
        String key = "SHOW".equals(objectType) ? "shows" : "movies";
        synchronized (LOCK) {
            try {
                JSONObject region = read(context).optJSONObject("countries");
                region = region == null ? null : region.optJSONObject(country);
                if (region == null || !region.has(key)) {
                    return null;
                }
                return decodeTitles(region.optJSONArray(key));
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    static void saveInTheaters(Context context, String country,
                               List<JustWatchClient.Title> titles) {
        if (context == null || country == null || country.isEmpty() || titles == null
                || titles.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context);
                JSONObject regions = regions(doc);
                JSONObject region = region(regions, country);
                JSONObject theaters = new JSONObject();
                theaters.put("at", System.currentTimeMillis());
                theaters.put("items", encodeTitles(titles));
                region.put("theaters", theaters);
                doc.put("countries", regions);
                write(context, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved list next time.
            }
        }
    }

    /** Returns the saved In theaters list for a region, or null when none was saved. */
    static List<JustWatchClient.Title> loadInTheaters(Context context, String country) {
        if (context == null || country == null || country.isEmpty()) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject regions = read(context).optJSONObject("countries");
                JSONObject region = regions == null ? null : regions.optJSONObject(country);
                JSONObject theaters = region == null ? null : region.optJSONObject("theaters");
                if (theaters == null) {
                    return null;
                }
                List<JustWatchClient.Title> titles = decodeTitles(theaters.optJSONArray("items"));
                return titles.isEmpty() ? null : titles;
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    static void saveSearch(Context context, String country, String objectType, String query,
                           List<JustWatchClient.Title> titles) {
        if (context == null || country == null || country.isEmpty() || query == null
                || query.trim().isEmpty() || titles == null || titles.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject doc = read(context);
                JSONObject regions = regions(doc);
                JSONObject region = region(regions, country);
                JSONObject searches = region.optJSONObject("searches");
                if (searches == null) {
                    searches = new JSONObject();
                }
                String key = searchKey(objectType, query);
                JSONObject entry = new JSONObject();
                entry.put("at", System.currentTimeMillis());
                entry.put("items", encodeTitles(titles));
                searches.put(key, entry);
                while (searches.length() > MAX_SEARCHES) {
                    // Drop the oldest saved search.
                    String oldest = null;
                    long oldestAt = Long.MAX_VALUE;
                    java.util.Iterator<String> keys = searches.keys();
                    while (keys.hasNext()) {
                        String name = keys.next();
                        JSONObject item = searches.optJSONObject(name);
                        long at = item == null ? 0L : item.optLong("at", 0L);
                        if (at <= oldestAt) {
                            oldestAt = at;
                            oldest = name;
                        }
                    }
                    if (oldest == null) {
                        break;
                    }
                    searches.remove(oldest);
                }
                region.put("searches", searches);
                doc.put("countries", regions);
                write(context, doc);
            } catch (Exception ignored) {
                // A failed cache write only means no saved results next time.
            }
        }
    }

    /** Returns saved results for this exact search, or null when none were saved. */
    static List<JustWatchClient.Title> loadSearch(Context context, String country,
                                                  String objectType, String query) {
        if (context == null || country == null || country.isEmpty() || query == null
                || query.trim().isEmpty()) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject regions = read(context).optJSONObject("countries");
                JSONObject region = regions == null ? null : regions.optJSONObject(country);
                JSONObject searches = region == null ? null : region.optJSONObject("searches");
                JSONObject entry = searches == null ? null
                        : searches.optJSONObject(searchKey(objectType, query));
                if (entry == null) {
                    return null;
                }
                List<JustWatchClient.Title> titles = decodeTitles(entry.optJSONArray("items"));
                return titles.isEmpty() ? null : titles;
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private static String searchKey(String objectType, String query) {
        String type = objectType == null ? "" : objectType.trim();
        return type + "|" + query.trim().toLowerCase(Locale.US);
    }

    private static JSONObject regions(JSONObject doc) {
        JSONObject regions = doc.optJSONObject("countries");
        return regions == null ? new JSONObject() : regions;
    }

    /** Returns the region record, making room when the list is full. */
    private static JSONObject region(JSONObject regions, String country) throws Exception {
        JSONObject region = regions.optJSONObject(country);
        if (region == null) {
            while (regions.length() >= MAX_COUNTRIES) {
                String first = regions.keys().next();
                regions.remove(first);
            }
            region = new JSONObject();
            regions.put(country, region);
        }
        return region;
    }

    private static JSONArray encodeTitles(List<JustWatchClient.Title> titles) {
        JSONArray array = new JSONArray();
        for (JustWatchClient.Title title : titles) {
            if (title == null || title.title == null || title.title.isEmpty()) {
                continue;
            }
            JSONObject object = new JSONObject();
            try {
                object.put("id", safe(title.id));
                object.put("type", safe(title.type));
                object.put("title", title.title);
                object.put("posterUrl", safe(title.posterUrl));
                object.put("backdropUrl", safe(title.backdropUrl));
                object.put("overview", safe(title.overview));
                object.put("fullPath", safe(title.fullPath));
                object.put("justWatchUrl", safe(title.justWatchUrl));
                object.put("year", title.year);
                object.put("runtime", title.runtime);
                JSONArray offers = new JSONArray();
                if (title.offers != null) {
                    for (JustWatchClient.Offer offer : title.offers) {
                        if (offer == null) {
                            continue;
                        }
                        JSONObject raw = new JSONObject();
                        raw.put("service", safe(offer.service));
                        raw.put("tech", safe(offer.tech));
                        raw.put("category", safe(offer.category));
                        raw.put("price", safe(offer.price));
                        raw.put("note", safe(offer.note));
                        raw.put("url", safe(offer.url));
                        raw.put("webUrl", safe(offer.webUrl));
                        raw.put("iconUrl", safe(offer.iconUrl));
                        raw.put("rank", offer.rank);
                        offers.put(raw);
                    }
                }
                object.put("offers", offers);
            } catch (Exception ignored) {
                // Skip a field that cannot be written.
            }
            array.put(object);
        }
        return array;
    }

    private static List<JustWatchClient.Title> decodeTitles(JSONArray array) {
        List<JustWatchClient.Title> titles = new ArrayList<>();
        if (array == null) {
            return titles;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject object = array.optJSONObject(i);
            if (object == null) {
                continue;
            }
            JustWatchClient.Title title = new JustWatchClient.Title();
            title.id = object.optString("id", "");
            title.type = object.optString("type", "");
            title.title = object.optString("title", "");
            if (title.title.isEmpty()) {
                continue;
            }
            title.posterUrl = object.optString("posterUrl", "");
            title.backdropUrl = object.optString("backdropUrl", "");
            title.overview = object.optString("overview", "");
            title.fullPath = object.optString("fullPath", "");
            title.justWatchUrl = object.optString("justWatchUrl", "");
            title.year = object.optInt("year", 0);
            title.runtime = object.optInt("runtime", 0);
            JSONArray offers = object.optJSONArray("offers");
            if (offers != null) {
                for (int j = 0; j < offers.length(); j++) {
                    JSONObject raw = offers.optJSONObject(j);
                    if (raw == null) {
                        continue;
                    }
                    JustWatchClient.Offer offer = new JustWatchClient.Offer();
                    offer.service = raw.optString("service", "");
                    offer.tech = raw.optString("tech", "");
                    offer.category = raw.optString("category", "");
                    offer.price = raw.optString("price", "");
                    offer.note = raw.optString("note", "");
                    offer.url = raw.optString("url", "");
                    offer.webUrl = raw.optString("webUrl", "");
                    offer.iconUrl = raw.optString("iconUrl", "");
                    offer.rank = raw.optInt("rank", JustWatchClient.CAT_BUY);
                    title.offers.add(offer);
                }
            }
            titles.add(title);
        }
        return titles;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static File cacheFile(Context context) {
        File dir = new File(context.getFilesDir(), "search_cache");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, "cache.json");
    }

    private static JSONObject read(Context context) {
        File source = cacheFile(context);
        if (!source.exists()) {
            return new JSONObject();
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
            return new JSONObject();
        }
        try {
            return new JSONObject(text.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void write(Context context, JSONObject doc) throws Exception {
        File target = cacheFile(context);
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
