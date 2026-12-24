package com.streamfinder.app;

import android.text.Html;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads title search results and streaming offers from JustWatch's public
 * GraphQL endpoint. The endpoint needs no API key. It is not an official
 * partner API, so its shape can change without notice.
 */
public final class JustWatchClient {
    private JustWatchClient() {}

    private static final String ENDPOINT = "https://apis.justwatch.com/graphql";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0 Mobile Safari/537.36 FieldOfStreams/1.1";

    private static final Pattern PRICE_PATTERN = Pattern.compile("([0-9]+(?:[.,][0-9]+)?)");

    private static final String QUERY =
            "query GetSuggestedTitles($country: Country!, $language: Language!, $first: Int!, $filter: TitleFilter) {"
                    + " popularTitles(country: $country, first: $first, filter: $filter) {"
                    + "  edges { node {"
                    + "   id objectType"
                    + "   content(country: $country, language: $language) {"
                    + "    title originalReleaseYear posterUrl fullPath shortDescription runtime"
                    + "    backdrops { backdropUrl }"
                    + "   }"
                    + "   offers(country: $country, platform: WEB) {"
                    + "    monetizationType retailPrice(language: $language) currency"
                    + "    standardWebURL deeplinkURL(platform: WEB) presentationType"
                    + "    package { clearName technicalName icon }"
                    + "   }"
                    + "  } }"
                    + " }"
                    + "}";

    public static final int CAT_FREE = 0;
    public static final int CAT_SUB = 1;
    public static final int CAT_RENT = 2;
    public static final int CAT_BUY = 3;
    public static final int CAT_CINEMA = 4;

    public static final class Offer {
        public String service = "";
        public String tech = "";
        public String category = "";
        public String price = "";
        public String note = "";
        public String url = "";
        public String webUrl = "";
        public String iconUrl = "";
        public int rank = CAT_BUY;

        /** True when the offer needs a one-time payment (rent or buy). */
        public boolean isPaid() {
            return rank == CAT_RENT || rank == CAT_BUY;
        }

        /** True when the offer is a cinema showtime or ticket link, not a stream. */
        public boolean isInTheaters() {
            return rank == CAT_CINEMA;
        }

        /** Badge label. A $ marks rent and buy offers; cinema offers say where to see the film. */
        public String badgeLabel() {
            if (isInTheaters()) {
                return "In theaters";
            }
            String label = ServiceCatalog.tagName(service);
            return isPaid() ? "$ " + label : label;
        }
    }

    public static final class Title {
        public String id = "";
        public String type = "";
        public String title = "";
        public String posterUrl = "";
        public String backdropUrl = "";
        public String overview = "";
        public String fullPath = "";
        public String justWatchUrl = "";
        public int year = 0;
        public int runtime = 0;
        public List<Offer> offers = new ArrayList<>();

        public boolean isShow() {
            return "SHOW".equals(type);
        }
    }

    public static List<Title> search(String query, String country, String language, String objectType)
            throws IOException {
        JSONObject filter = new JSONObject();
        try {
            filter.put("searchQuery", query);
            if ("CINEMA".equals(objectType)) {
                filter.put("objectTypes", arrayOf("MOVIE"));
                filter.put("monetizationTypes", arrayOf("CINEMA"));
            } else if ("MOVIE".equals(objectType) || "SHOW".equals(objectType)) {
                filter.put("objectTypes", arrayOf(objectType));
            }
        } catch (JSONException e) {
            throw new IOException("Could not prepare the availability request.", e);
        }
        return fetchTitles(country, language, filter, 12);
    }

    /** Movies with a cinema offer in the region, most popular first. */
    public static List<Title> inTheaters(String country, String language) throws IOException {
        JSONObject filter = new JSONObject();
        try {
            filter.put("objectTypes", arrayOf("MOVIE"));
            filter.put("monetizationTypes", arrayOf("CINEMA"));
        } catch (JSONException e) {
            throw new IOException("Could not prepare the availability request.", e);
        }
        return fetchTitles(country, language, filter, 24);
    }

    /** Popular movies or shows for the region, most popular first. Pass "MOVIE", "SHOW", or "". */
    public static List<Title> popular(String country, String language, String objectType)
            throws IOException {
        JSONObject filter = new JSONObject();
        try {
            if ("MOVIE".equals(objectType) || "SHOW".equals(objectType)) {
                filter.put("objectTypes", arrayOf(objectType));
            }
        } catch (JSONException e) {
            throw new IOException("Could not prepare the availability request.", e);
        }
        return fetchTitles(country, language, filter, 12);
    }

    private static JSONArray arrayOf(String value) throws JSONException {
        JSONArray array = new JSONArray();
        array.put(value);
        return array;
    }

    private static List<Title> fetchTitles(String country, String language, JSONObject filter, int first)
            throws IOException {
        List<Title> titles = fetchTitlesOnce(country, language, filter, first);
        if (titles.isEmpty()) {
            // JustWatch can send an empty list on a transient error. Try one more time.
            try {
                Thread.sleep(600);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return titles;
            }
            titles = fetchTitlesOnce(country, language, filter, first);
        }
        return titles;
    }

    private static List<Title> fetchTitlesOnce(String country, String language, JSONObject filter, int first)
            throws IOException {
        String text;
        try {
            JSONObject variables = new JSONObject();
            variables.put("country", country);
            variables.put("language", language);
            variables.put("first", first);
            variables.put("filter", filter);

            JSONObject request = new JSONObject();
            request.put("operationName", "GetSuggestedTitles");
            request.put("variables", variables);
            request.put("query", QUERY);

            text = post(request.toString());
        } catch (JSONException e) {
            throw new IOException("Could not prepare the availability request.", e);
        }

        try {
            JSONObject root = new JSONObject(text);

            JSONArray errors = root.optJSONArray("errors");
            if (errors != null && errors.length() > 0) {
                JSONObject firstError = errors.optJSONObject(0);
                String message = firstError != null
                        ? firstError.optString("message", "Availability error") : "Availability error";
                throw new IOException(message);
            }

            JSONObject data = root.optJSONObject("data");
            JSONObject popular = data != null ? data.optJSONObject("popularTitles") : null;
            JSONArray edges = popular != null ? popular.optJSONArray("edges") : null;
            List<Title> titles = new ArrayList<>();
            if (edges == null) {
                return titles;
            }

            for (int i = 0; i < edges.length(); i++) {
                JSONObject edge = edges.optJSONObject(i);
                JSONObject node = edge != null ? edge.optJSONObject("node") : null;
                Title title = parseTitleNode(node);
                if (title != null) {
                    titles.add(title);
                }
            }
            return titles;
        } catch (JSONException e) {
            throw new IOException("The availability service sent an unexpected response.", e);
        }
    }

    /** Builds a Title from a JustWatch node that has a content object. Returns null when it is empty. */
    private static Title parseTitleNode(JSONObject node) {
        JSONObject content = node != null ? node.optJSONObject("content") : null;
        if (content == null) {
            return null;
        }
        Title title = new Title();
        title.id = value(node, "id");
        title.type = value(node, "objectType");
        title.title = cleanHtml(value(content, "title"));
        title.year = content.optInt("originalReleaseYear", 0);
        title.runtime = content.optInt("runtime", 0);
        title.overview = cleanHtml(value(content, "shortDescription"));
        title.posterUrl = imageUrl(value(content, "posterUrl"), "s276", "jpg");
        title.fullPath = value(content, "fullPath");

        JSONArray backdrops = content.optJSONArray("backdrops");
        if (backdrops != null && backdrops.length() > 0) {
            JSONObject backdrop = backdrops.optJSONObject(0);
            if (backdrop != null) {
                title.backdropUrl = imageUrl(value(backdrop, "backdropUrl"), "s1440", "jpg");
            }
        }

        String path = title.fullPath;
        if (!path.isEmpty() && !path.startsWith("/")) {
            path = "/" + path;
        }
        title.justWatchUrl = "https://www.justwatch.com" + path;
        title.offers = parseOffers(node.optJSONArray("offers"));
        return title.title.isEmpty() ? null : title;
    }

    private static final String SIMILAR_QUERY =
            "query GetSimilarTitles($country: Country!, $language: Language!, $first: Int!, $filter: TitleFilter, $limit: Int!) {"
                    + " popularTitles(country: $country, first: $first, filter: $filter) {"
                    + "  edges { node { id objectType"
                    + "   ... on MovieOrShow {"
                    + "    similarTitles(country: $country, limit: $limit) {"
                    + "     id objectType"
                    + "     content(country: $country, language: $language) {"
                    + "      title originalReleaseYear posterUrl fullPath shortDescription runtime"
                    + "      backdrops { backdropUrl }"
                    + "     }"
                    + "     offers(country: $country, platform: WEB) {"
                    + "      monetizationType retailPrice(language: $language) currency"
                    + "      standardWebURL deeplinkURL(platform: WEB) presentationType"
                    + "      package { clearName technicalName icon }"
                    + "     }"
                    + "    }"
                    + "   }"
                    + "  } }"
                    + " }"
                    + "}";

    /**
     * Finds titles that JustWatch lists as similar to the given movie or show.
     * Returns an empty list when JustWatch has no match for the seed title.
     */
    public static List<Title> similar(String seedTitle, String seedType, String country,
                                       String language, int limit) throws IOException {
        List<Title> titles = new ArrayList<>();
        if (seedTitle == null || seedTitle.trim().isEmpty()) {
            return titles;
        }
        String text;
        try {
            JSONObject filter = new JSONObject();
            filter.put("searchQuery", seedTitle.trim());
            if ("MOVIE".equals(seedType)) {
                filter.put("objectTypes", arrayOf("MOVIE"));
            } else if ("SHOW".equals(seedType)) {
                filter.put("objectTypes", arrayOf("SHOW"));
            }
            JSONObject variables = new JSONObject();
            variables.put("country", country);
            variables.put("language", language);
            variables.put("first", 1);
            variables.put("limit", Math.max(1, Math.min(limit, 20)));
            variables.put("filter", filter);

            JSONObject request = new JSONObject();
            request.put("operationName", "GetSimilarTitles");
            request.put("variables", variables);
            request.put("query", SIMILAR_QUERY);
            text = post(request.toString());
        } catch (JSONException e) {
            throw new IOException("Could not prepare the suggestion request.", e);
        }

        try {
            JSONObject root = new JSONObject(text);
            JSONArray errors = root.optJSONArray("errors");
            if (errors != null && errors.length() > 0) {
                throw new IOException("Suggestion error");
            }
            JSONObject data = root.optJSONObject("data");
            JSONObject popular = data != null ? data.optJSONObject("popularTitles") : null;
            JSONArray edges = popular != null ? popular.optJSONArray("edges") : null;
            if (edges == null || edges.length() == 0) {
                return titles;
            }
            JSONObject edge = edges.optJSONObject(0);
            JSONObject seed = edge != null ? edge.optJSONObject("node") : null;
            JSONArray similar = seed != null ? seed.optJSONArray("similarTitles") : null;
            if (similar == null) {
                return titles;
            }
            for (int i = 0; i < similar.length(); i++) {
                Title title = parseTitleNode(similar.optJSONObject(i));
                if (title != null) {
                    titles.add(title);
                }
            }
            return titles;
        } catch (JSONException e) {
            throw new IOException("The availability service sent an unexpected response.", e);
        }
    }

    private static String post(String body) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(16000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Origin", "https://www.justwatch.com");
            connection.setRequestProperty("Referer", "https://www.justwatch.com/");

            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }

            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new IOException("Availability service returned HTTP " + code + ".");
            }
            if (text.isEmpty()) {
                throw new IOException("Availability service returned an empty response.");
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

    private static List<Offer> parseOffers(JSONArray rawOffers) {
        Map<String, Offer> best = new LinkedHashMap<>();
        if (rawOffers == null) {
            return new ArrayList<>();
        }

        for (int i = 0; i < rawOffers.length(); i++) {
            JSONObject raw = rawOffers.optJSONObject(i);
            if (raw == null) {
                continue;
            }
            String monetization = value(raw, "monetizationType");
            int rank = rankOf(monetization);
            if (rank < CAT_FREE || rank > CAT_CINEMA) {
                continue; // Skip physical discs and other non-watch types.
            }
            boolean cinema = rank == CAT_CINEMA;

            JSONObject pkg = raw.optJSONObject("package");
            if (pkg == null) {
                continue;
            }
            // Keep digital watch options only: skip discs and other physical media.
            String presentation = value(raw, "presentationType").toUpperCase(Locale.US);
            if ("DVD".equals(presentation) || presentation.startsWith("BLURAY")) {
                continue;
            }

            String tech = value(pkg, "technicalName").toLowerCase(Locale.US);
            String name = cleanHtml(value(pkg, "clearName"));
            if (tech.isEmpty()) {
                tech = name.toLowerCase(Locale.US);
            }
            if (!cinema && (tech.contains("dvd") || tech.contains("barnesnoble")
                    || tech.contains("barnesandnoble") || tech.equals("fandango"))) {
                continue;
            }

            String web = decodeUrl(value(raw, "standardWebURL"));
            String deep = decodeUrl(value(raw, "deeplinkURL"));
            String url = deep.startsWith("http") ? deep : web;
            if (!url.startsWith("http")) {
                continue;
            }

            Offer offer = new Offer();
            offer.service = name.isEmpty() ? tech : name;
            offer.tech = tech;
            offer.rank = rank;
            offer.category = categoryKey(rank);
            offer.price = cleanHtml(value(raw, "retailPrice"));
            offer.url = url;
            offer.webUrl = web;
            offer.iconUrl = imageUrl(value(pkg, "icon"), "s100", "png");
            offer.note = noteFor(monetization, rank, offer.price);

            String key = tech + "|" + rank;
            Offer previous = best.get(key);
            if (previous == null || cheaper(offer.price, previous.price)) {
                best.put(key, offer);
            }
        }

        List<Offer> offers = new ArrayList<>(best.values());
        Collections.sort(offers, new Comparator<Offer>() {
            @Override
            public int compare(Offer a, Offer b) {
                if (a.rank != b.rank) {
                    return Integer.compare(a.rank, b.rank);
                }
                int name = a.service.compareToIgnoreCase(b.service);
                if (name != 0) {
                    return name;
                }
                double pa = parsePrice(a.price);
                double pb = parsePrice(b.price);
                return Double.compare(pa < 0 ? Double.MAX_VALUE : pa, pb < 0 ? Double.MAX_VALUE : pb);
            }
        });
        return offers;
    }

    private static int rankOf(String monetization) {
        switch (monetization) {
            case "FREE":
            case "ADS":
            case "FAST":
                return CAT_FREE;
            case "FLATRATE":
                return CAT_SUB;
            case "RENT":
                return CAT_RENT;
            case "BUY":
                return CAT_BUY;
            case "CINEMA":
                return CAT_CINEMA;
            default:
                return -1;
        }
    }

    private static String categoryKey(int rank) {
        switch (rank) {
            case CAT_FREE:
                return "free";
            case CAT_SUB:
                return "subscription";
            case CAT_RENT:
                return "rent";
            case CAT_BUY:
                return "buy";
            case CAT_CINEMA:
                return "cinema";
            default:
                return "other";
        }
    }

    private static String noteFor(String monetization, int rank, String price) {
        switch (rank) {
            case CAT_FREE:
                return "ADS".equals(monetization) || "FAST".equals(monetization) ? "Free with ads" : "";
            case CAT_SUB:
                return "";
            case CAT_RENT:
                return price.isEmpty() ? "Rent" : price + " rental";
            case CAT_BUY:
                return price.isEmpty() ? "Buy" : price + " to buy";
            case CAT_CINEMA:
                return "Showtimes and tickets";
            default:
                return "Available";
        }
    }

    private static boolean cheaper(String candidate, String existing) {
        double a = parsePrice(candidate);
        double b = parsePrice(existing);
        return a >= 0 && (b < 0 || a < b);
    }

    private static double parsePrice(String price) {
        if (price == null || price.isEmpty()) {
            return -1;
        }
        Matcher matcher = PRICE_PATTERN.matcher(price);
        if (!matcher.find()) {
            return -1;
        }
        try {
            return Double.parseDouble(matcher.group(1).replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String imageUrl(String raw, String profile, String format) {
        if (raw == null || raw.isEmpty() || "null".equals(raw)) {
            return "";
        }
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            return raw;
        }
        if (raw.startsWith("//")) {
            return "https:" + raw;
        }
        String path = raw.startsWith("/") ? raw : "/" + raw;
        return ("https://images.justwatch.com" + path)
                .replace("{profile}", profile)
                .replace("{format}", format);
    }

    private static String decodeUrl(String raw) {
        if (raw == null || raw.isEmpty() || "null".equals(raw)) {
            return "";
        }
        return raw.replace("&amp;", "&").trim();
    }

    private static String cleanHtml(String raw) {
        if (raw == null || raw.isEmpty() || "null".equals(raw)) {
            return "";
        }
        if (raw.indexOf('<') >= 0 || raw.indexOf('&') >= 0) {
            try {
                return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim();
            } catch (Exception ignored) {
                // Fall through to the plain value.
            }
        }
        return raw.trim();
    }

    private static String value(JSONObject object, String key) {
        if (object == null || object.isNull(key)) {
            return "";
        }
        return object.optString(key, "");
    }
}
