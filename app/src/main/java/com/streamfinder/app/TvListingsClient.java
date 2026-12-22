package com.streamfinder.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads US TV listings from LiveSoccerTV's public daily schedule pages.
 * Used only to fill soccer games where ESPN sends no broadcast name.
 * The pages are public HTML behind a rate limiter, so pages are read one at a
 * time with a short pause, cached, and skipped for a while after a 429 or 403.
 * The app's own User-Agent is required; a browser name makes the site's bot
 * check return 403 to the Android HTTP client.
 */
final class TvListingsClient {
    private TvListingsClient() {}

    private static final String BASE = "https://www.livesoccertv.com/schedules/";
    private static final String USER_AGENT = "FieldOfStreams/" + PlexClient.VERSION + " (Android)";
    private static final long WINDOW_PAST_MS = 5L * 24 * 60 * 60 * 1000;
    private static final long WINDOW_FUTURE_MS = 9L * 24 * 60 * 60 * 1000;
    private static final long CACHE_TTL_MS = 20L * 60 * 1000;
    private static final long RATE_LIMIT_PAUSE_MS = 15L * 60 * 1000;
    private static final long ERROR_PAUSE_MS = 2L * 60 * 1000;
    private static final long REQUEST_GAP_MS = 800;
    private static final long MATCH_TIME_SLACK_MS = 12L * 60 * 60 * 1000;
    private static final int MAX_CHANNELS = 4;

    private static final Pattern ROW = Pattern.compile(
            "<tr\\s+id=\"\\d+\"[^>]*?data-ko=\"([^\"]*)\"[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern MATCH_LINK = Pattern.compile(
            "<a\\s+href=\"/match/[^\"]*\"[^>]*>", Pattern.DOTALL);
    private static final Pattern TITLE_ATTR = Pattern.compile("title=\"([^\"]+)\"");
    private static final Pattern CHANNEL_BLOCK = Pattern.compile(
            "<div class=\"mchannels[^\"]*\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern CHANNEL_LINK = Pattern.compile(
            "<a\\s+([^>]*)>([^<]*)</a>", Pattern.DOTALL);
    private static final Pattern SPLIT_TEAMS = Pattern.compile(
            "\\s+vs\\.?\\s+|\\s+v\\.?\\s+", Pattern.CASE_INSENSITIVE);

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "fc", "cf", "cd", "sc", "ac", "afc", "c", "d", "club", "de", "futbol", "football",
            "the", "and", "calcio", "ssc", "us", "uc", "aj", "as", "sd", "rc", "rcd", "ud",
            "sv", "vfb", "tsg", "fsv", "bsc", "krc", "rsc", "kv", "rkc", "pec", "sbv", "sk",
            "bk", "if", "fk", "nk", "hnk"));

    private static final Set<String> SQUAD_WORDS = new HashSet<>(Arrays.asList(
            "b", "ii", "u18", "u21", "u23", "women", "wfc", "reserves", "reserve"));

    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        addAlias("hearts", "heart of midlothian");
        addAlias("spurs", "tottenham hotspur");
        addAlias("wolves", "wolverhampton wanderers");
        addAlias("wolverhampton", "wolverhampton wanderers");
        addAlias("brighton", "brighton and hove albion");
        addAlias("sporting", "sporting cp");
        addAlias("sporting lisbon", "sporting cp");
        addAlias("man utd", "manchester united");
        addAlias("man united", "manchester united");
        addAlias("man city", "manchester city");
        addAlias("newcastle", "newcastle united");
        addAlias("nottingham", "nottingham forest");
        addAlias("coventry", "coventry city");
        addAlias("ipswich", "ipswich town");
        addAlias("hull", "hull city");
        addAlias("leeds", "leeds united");
        addAlias("bournemouth", "afc bournemouth");
        addAlias("wba", "west bromwich albion");
        addAlias("qpr", "queens park rangers");
        addAlias("pne", "preston north end");
        addAlias("west ham", "west ham united");
        addAlias("leicester", "leicester city");
        addAlias("norwich", "norwich city");
        addAlias("swansea", "swansea city");
        addAlias("cardiff", "cardiff city");
        addAlias("stoke", "stoke city");
        addAlias("sheffield utd", "sheffield united");
        addAlias("sheff utd", "sheffield united");
        addAlias("psv", "psv eindhoven");
        addAlias("az", "az alkmaar");
        addAlias("nec", "nec nijmegen");
        addAlias("feyenoord", "feyenoord rotterdam");
    }

    private static void addAlias(String from, String to) {
        ALIASES.put(from, to);
    }

    private static final class Row {
        final String home;
        final String away;
        final long startMillis;
        final List<String> channels;

        Row(String home, String away, long startMillis, List<String> channels) {
            this.home = home;
            this.away = away;
            this.startMillis = startMillis;
            this.channels = channels;
        }
    }

    private static final class DayResult {
        final List<Row> rows;
        final long fetchedAt;

        DayResult(List<Row> rows, long fetchedAt) {
            this.rows = rows;
            this.fetchedAt = fetchedAt;
        }
    }

    /** A network lookup for one game. Apply it on the UI thread so cards never change mid-draw. */
    static final class Listing {
        final SportsClient.Event event;
        final List<String> channels;

        Listing(SportsClient.Event event, List<String> channels) {
            this.event = event;
            this.channels = channels;
        }
    }

    private static final Map<String, DayResult> CACHE = new HashMap<>();
    private static final Object FETCH_LOCK = new Object();
    private static long pauseUntil = 0;

    /**
     * Finds US networks for soccer events within the Sports window that have no
     * network from ESPN. Runs on a background thread and does not change events.
     * Never throws.
     */
    static List<Listing> lookup(List<SportsClient.Event> events) {
        List<Listing> found = new ArrayList<>();
        if (events == null || events.isEmpty()) {
            return found;
        }
        try {
            long now = System.currentTimeMillis();
            List<SportsClient.Event> blanks = new ArrayList<>();
            Map<String, Boolean> needed = new LinkedHashMap<>();
            for (SportsClient.Event event : events) {
                if (!event.leaguePath.startsWith("soccer/")) {
                    continue;
                }
                if (!event.broadcasts.isEmpty() || event.homeName.isEmpty() || event.awayName.isEmpty()) {
                    continue;
                }
                if (event.startMillis < now - WINDOW_PAST_MS || event.startMillis > now + WINDOW_FUTURE_MS) {
                    continue;
                }
                blanks.add(event);
                needed.put(easternDate(event.startMillis), Boolean.TRUE);
            }
            if (blanks.isEmpty()) {
                return found;
            }
            Map<String, DayResult> pages = loadPages(needed.keySet(), now);
            for (SportsClient.Event event : blanks) {
                DayResult page = pages.get(easternDate(event.startMillis));
                Row match = findRowOn(event, page);
                if (match != null && !match.channels.isEmpty()) {
                    found.add(new Listing(event, match.channels));
                }
            }
        } catch (Exception ignored) {
            // TV listings are a fallback only.
        }
        return found;
    }

    /** Adds the looked-up networks and watch services to the events. Call on the UI thread. */
    static void apply(List<Listing> listings) {
        if (listings == null) {
            return;
        }
        for (Listing listing : listings) {
            SportsClient.Event event = listing.event;
            Set<String> labels = new LinkedHashSet<>();
            for (String name : listing.channels) {
                labels.add(name);
                if (labels.size() >= MAX_CHANNELS) {
                    break;
                }
            }
            for (String label : labels) {
                if (!event.broadcasts.contains(label)) {
                    event.broadcasts.add(label);
                }
            }
            for (String label : event.broadcasts) {
                ServiceCatalog.Service service = ServiceCatalog.serviceForBroadcast(label);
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
    }

    /** Loads each needed day one at a time. Future days come first so they win if a limit hits. */
    private static Map<String, DayResult> loadPages(Set<String> dates, long now) {
        Map<String, DayResult> pages = new HashMap<>();
        List<String> ordered = new ArrayList<>(dates);
        final String today = easternDate(now);
        Collections.sort(ordered, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                boolean aFuture = a.compareTo(today) >= 0;
                boolean bFuture = b.compareTo(today) >= 0;
                if (aFuture != bFuture) {
                    return aFuture ? -1 : 1;
                }
                return aFuture ? a.compareTo(b) : b.compareTo(a);
            }
        });
        boolean requested = false;
        for (String date : ordered) {
            synchronized (FETCH_LOCK) {
                DayResult cached = CACHE.get(date);
                if (cached != null && now - cached.fetchedAt < CACHE_TTL_MS) {
                    pages.put(date, cached);
                    continue;
                }
                if (cached != null) {
                    CACHE.remove(date);
                }
                if (System.currentTimeMillis() < pauseUntil) {
                    continue;
                }
                if (requested) {
                    try {
                        Thread.sleep(REQUEST_GAP_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return pages;
                    }
                    if (System.currentTimeMillis() < pauseUntil) {
                        continue;
                    }
                }
                requested = true;
                FetchResult result = fetchDay(date);
                if (result.page != null) {
                    CACHE.put(date, result.page);
                    pages.put(date, result.page);
                }
                if (result.pauseMillis > 0) {
                    pauseUntil = System.currentTimeMillis() + result.pauseMillis;
                    continue;
                }
            }
        }
        return pages;
    }

    private static final class FetchResult {
        final DayResult page;
        final long pauseMillis;

        FetchResult(DayResult page, long pauseMillis) {
            this.page = page;
            this.pauseMillis = pauseMillis;
        }
    }

    private static Row findRowOn(SportsClient.Event event, DayResult result) {
        if (result == null || result.rows.isEmpty()) {
            return null;
        }
        String home = normTeam(event.homeName);
        String away = normTeam(event.awayName);
        if (home.isEmpty() || away.isEmpty()) {
            return null;
        }
        for (Row row : result.rows) {
            if (row.startMillis > 0
                    && Math.abs(row.startMillis - event.startMillis) > MATCH_TIME_SLACK_MS) {
                continue;
            }
            boolean straight = teamMatch(home, normTeam(row.home)) && teamMatch(away, normTeam(row.away));
            boolean swapped = teamMatch(home, normTeam(row.away)) && teamMatch(away, normTeam(row.home));
            if (straight || swapped) {
                return row;
            }
        }
        return null;
    }

    private static String easternDate(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
        return format.format(new Date(millis));
    }

    private static FetchResult fetchDay(String date) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(BASE + date + "/");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            if (code == 429 || code == 403) {
                return new FetchResult(null, RATE_LIMIT_PAUSE_MS);
            }
            if (code < 200 || code >= 300) {
                return new FetchResult(null, 0);
            }
            String html = readAll(connection.getInputStream());
            DayResult parsed = parseDay(html);
            if (parsed.rows.isEmpty()) {
                return new FetchResult(null, ERROR_PAUSE_MS);
            }
            return new FetchResult(parsed, 0);
        } catch (Exception e) {
            return new FetchResult(null, ERROR_PAUSE_MS);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static DayResult parseDay(String html) {
        List<Row> rows = new ArrayList<>();
        Matcher rowMatcher = ROW.matcher(html);
        while (rowMatcher.find()) {
            String ko = rowMatcher.group(1);
            String body = rowMatcher.group(2);
            Matcher link = MATCH_LINK.matcher(body);
            if (!link.find()) {
                continue;
            }
            Matcher titleMatcher = TITLE_ATTR.matcher(link.group());
            if (!titleMatcher.find()) {
                continue;
            }
            String[] teams = splitTeams(decodeEntities(titleMatcher.group(1)));
            if (teams == null) {
                continue;
            }
            List<String> channels = new ArrayList<>();
            List<String> rawNames = new ArrayList<>();
            Matcher block = CHANNEL_BLOCK.matcher(body);
            if (block.find()) {
                Matcher channel = CHANNEL_LINK.matcher(block.group(1));
                while (channel.find()) {
                    String attrs = channel.group(1);
                    if (attrs.indexOf("/channels/") < 0 || attrs.indexOf("homech") < 0) {
                        continue;
                    }
                    Matcher nameMatcher = TITLE_ATTR.matcher(attrs);
                    String name = nameMatcher.find()
                            ? nameMatcher.group(1) : channel.group(2);
                    name = cleanRawChannel(decodeEntities(name));
                    if (name.isEmpty()) {
                        continue;
                    }
                    rawNames.add(name);
                    String normalized = normalizeChannel(name);
                    if (!normalized.isEmpty() && !channels.contains(normalized)) {
                        channels.add(normalized);
                    }
                }
            }
            if (channels.isEmpty() && !rawNames.isEmpty()) {
                channels.add(rawNames.get(0));
            }
            rows.add(new Row(teams[0], teams[1], parseEastern(ko), channels));
        }
        return new DayResult(rows, System.currentTimeMillis());
    }

    private static String[] splitTeams(String name) {
        String[] parts = SPLIT_TEAMS.split(name.trim(), 2);
        if (parts.length != 2) {
            return null;
        }
        String home = parts[0].trim();
        String away = parts[1].trim();
        if (home.isEmpty() || away.isEmpty()) {
            return null;
        }
        return new String[]{home, away};
    }

    private static long parseEastern(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0;
        }
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            Date parsed = format.parse(value.trim());
            return parsed == null ? 0 : parsed.getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Keeps the network name short and drops bundle or duplicate stream names. */
    private static String normalizeChannel(String raw) {
        String name = raw.trim();
        String lower = name.toLowerCase(Locale.US);
        if (lower.equals("fubotv") || lower.equals("fubo") || lower.startsWith("fubotv ")) {
            return "";
        }
        if (lower.equals("universo") || lower.equals("universo now")) {
            return "Universo";
        }
        if (lower.equals("telemundo") || lower.equals("telemundo deportes en vivo")) {
            return "Telemundo";
        }
        if (lower.equals("nbcsn") || lower.equals("nbc")) {
            return "NBC";
        }
        if (lower.startsWith("bein sports")) {
            return "beIN Sports";
        }
        if (lower.equals("fox sports 2 usa")) {
            return "FS2";
        }
        if (lower.startsWith("tudn")) {
            return "TUDN";
        }
        if (lower.equals("dazn usa")) {
            return "DAZN";
        }
        return name;
    }

    private static String cleanRawChannel(String name) {
        String text = name == null ? "" : name.trim();
        String lower = text.toLowerCase(Locale.US);
        int cut = lower.indexOf(" (live stream available)");
        if (cut >= 0) {
            text = text.substring(0, cut).trim();
        }
        return text;
    }

    private static String normTeam(String name) {
        String text = name == null ? "" : name.toLowerCase(Locale.US).replace("&", " and ");
        String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        plain = plain.replaceAll("[^a-z0-9]+", " ").trim();
        String alias = ALIASES.get(plain);
        return alias != null ? alias : plain;
    }

    private static List<String> tokens(String normalized) {
        List<String> result = new ArrayList<>();
        for (String word : normalized.split(" ")) {
            if (!word.isEmpty() && !STOP_WORDS.contains(word)) {
                result.add(word);
            }
        }
        if (result.isEmpty() && !normalized.isEmpty()) {
            for (String word : normalized.split(" ")) {
                if (!word.isEmpty()) {
                    result.add(word);
                }
            }
        }
        return result;
    }

    private static String squadMarker(List<String> tokens) {
        StringBuilder marker = new StringBuilder();
        for (String word : tokens) {
            if (SQUAD_WORDS.contains(word)) {
                marker.append(word).append(' ');
            }
        }
        return marker.toString();
    }

    private static boolean teamMatch(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        List<String> ta = tokens(a);
        List<String> tb = tokens(b);
        if (ta.isEmpty() || tb.isEmpty()) {
            return false;
        }
        if (ta.equals(tb)) {
            return true;
        }
        if (!squadMarker(ta).equals(squadMarker(tb))) {
            return false;
        }
        List<String> small = ta.size() <= tb.size() ? ta : tb;
        List<String> big = ta.size() <= tb.size() ? tb : ta;
        if (!big.containsAll(small)) {
            return false;
        }
        for (String word : small) {
            if (word.length() >= 5 && big.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static String decodeEntities(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&amp;", "&")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&quot;", "\"")
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
    }

    private static String readAll(InputStream stream) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                builder.append(buffer, 0, count);
            }
        }
        return builder.toString();
    }
}
