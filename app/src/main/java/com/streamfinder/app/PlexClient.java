package com.streamfinder.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Small client for plex.tv sign-in and the Plex Media Server HTTP API.
 * The access token is sent in the X-Plex-Token header only. It is never put in
 * URLs or log messages.
 */
public final class PlexClient {
    private PlexClient() {}

    public static final String PRODUCT = "Field of Streams";
    public static final String VERSION = "1.42.0";
    private static final String PLEX_TV = "https://plex.tv";
    private static final String USER_AGENT = "FieldOfStreams/" + VERSION + " (Android)";

    public static final class Pin {
        public long id;
        public String code = "";
        public String authUrl = "";
    }

    public static final class Connection {
        public String uri = "";
        public String address = "";
        public int port;
        public boolean local;
        public boolean relay;
        public String label = "";
        int rank;
    }

    public static final class Server {
        public String name = "Plex Server";
        public String clientIdentifier = "";
        public String accessToken = "";
        public boolean owned;
        public boolean httpsRequired;
        public final List<Connection> connections = new ArrayList<>();
    }

    public static final class Library {
        public String key = "";
        public String title = "";
        public String type = "";
    }

    public static final class Part {
        public String key = "";
        public String container = "";
        public String videoCodec = "";
        public String audioCodec = "";
        public long durationMs;
        public final List<Stream> streams = new ArrayList<>();
    }

    /** One audio, video, or subtitle stream inside a media part. */
    public static final class Stream {
        public String id = "";
        /** 1 video, 2 audio, 3 subtitle. */
        public int streamType = 0;
        /** Track order inside the file, or -1 when Plex does not send one. */
        public int index = -1;
        public String codec = "";
        public String languageCode = "";
        public String language = "";
        public String title = "";
        public String displayTitle = "";
        /** Plex address for a subtitle file, for example /library/streams/123. */
        public String key = "";
        public boolean selected = false;
        public boolean forced = false;
        public int channels = 0;

        public boolean isAudio() {
            return streamType == 2;
        }

        public boolean isSubtitle() {
            return streamType == 3;
        }

        /** Image subtitles such as PGS cannot be drawn as text by this app. */
        public boolean isImageSubtitle() {
            String value = codec == null ? "" : codec.toLowerCase(Locale.US);
            return "pgs".equals(value) || "pgssub".equals(value) || "hdmv_pgs_subtitle".equals(value)
                    || "vobsub".equals(value) || "dvdsub".equals(value) || "dvd_subtitle".equals(value)
                    || "dvbsub".equals(value) || "dvb_subtitle".equals(value);
        }
    }

    public static final class Item {
        public String ratingKey = "";
        public String key = "";
        public String type = "";
        public String title = "";
        public String showTitle = "";
        /** Rating key of the show for an episode, or empty. */
        public String showKey = "";
        public String parentTitle = "";
        public String summary = "";
        public String thumb = "";
        public String art = "";
        public String year = "";
        public int seasonIndex = -1;
        public int episodeIndex = -1;
        public long durationMs;
        /** Epoch seconds when the item was added to the library, or 0 when unknown. */
        public long addedAt;
        /** Number of times Plex marks this item as watched, or 0 when unwatched. */
        public int viewCount;
        /** Playback position Plex has saved for this item, in milliseconds. */
        public long viewOffsetMs;
        /** Epoch seconds of the last view on Plex, or 0 when unknown. */
        public long lastViewedAt;
        public final List<Part> parts = new ArrayList<>();

        /** True when Plex marks this item as watched on the server. */
        public boolean isWatched() {
            return viewCount > 0;
        }

        public boolean isShow() {
            return "show".equals(type) || "season".equals(type);
        }

        public boolean isEpisode() {
            return "episode".equals(type);
        }

        public String episodeCode() {
            if (seasonIndex < 0 && episodeIndex < 0) {
                return "";
            }
            return String.format(Locale.US, "S%02dE%02d",
                    Math.max(seasonIndex, 0), Math.max(episodeIndex, 0));
        }

        public String playableTitle() {
            if (isEpisode() && !showTitle.isEmpty()) {
                StringBuilder builder = new StringBuilder(showTitle);
                String code = episodeCode();
                if (!code.isEmpty()) {
                    builder.append(" \u00B7 ").append(code);
                }
                if (!title.isEmpty()) {
                    builder.append(" \u00B7 ").append(title);
                }
                return builder.toString();
            }
            return title;
        }
    }

    public static final class Page {
        public final List<Item> items = new ArrayList<>();
        public int totalSize;
    }

    /** A server, a working connection to it, and its movie/TV libraries. */
    public static final class Connected {
        public Server server;
        public Connection connection;
        public List<Library> libraries = new ArrayList<>();
    }

    public static String newClientId() {
        return "field-of-streams-" + UUID.randomUUID().toString();
    }

    public static Pin createPin(String clientId) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = open(PLEX_TV + "/api/v2/pins?strong=true", clientId, null);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(0);
            connection.getOutputStream().close();
            String text = readResponse(connection);
            JSONObject root = new JSONObject(text);
            Pin pin = new Pin();
            pin.id = root.optLong("id", 0);
            pin.code = root.optString("code", "");
            if (pin.id == 0 || pin.code.isEmpty()) {
                throw new IOException("Plex did not return a sign-in code.");
            }
            pin.authUrl = "https://app.plex.tv/auth#?clientID=" + Uri.encode(clientId)
                    + "&code=" + Uri.encode(pin.code)
                    + "&context%5Bdevice%5D%5Bproduct%5D=" + Uri.encode(PRODUCT);
            return pin;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected sign-in response.", e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Returns the auth token when the user approved the PIN, or null when still waiting. */
    public static String pollPin(String clientId, long pinId) throws IOException {
        String text = get(PLEX_TV + "/api/v2/pins/" + pinId, clientId, null);
        try {
            JSONObject root = new JSONObject(text);
            if (root.isNull("authToken")) {
                return null;
            }
            String token = root.optString("authToken", "");
            return token.isEmpty() ? null : token;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected sign-in response.", e);
        }
    }

    public static List<Server> getServers(String clientId, String token) throws IOException {
        String text = get(PLEX_TV + "/api/v2/resources?includeHttps=1&includeRelay=1", clientId, token);
        try {
            JSONArray array;
            String trimmed = text.trim();
            if (trimmed.startsWith("[")) {
                array = new JSONArray(trimmed);
            } else {
                JSONObject root = new JSONObject(trimmed);
                array = root.optJSONArray("resources");
                if (array == null) {
                    array = root.optJSONArray("MediaContainer");
                }
            }
            List<Server> servers = new ArrayList<>();
            if (array == null) {
                return servers;
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject resource = array.optJSONObject(i);
                if (resource == null || !providesServer(resource.optString("provides", ""))) {
                    continue;
                }
                Server server = new Server();
                server.name = resource.optString("name", "Plex Server");
                server.clientIdentifier = resource.optString("clientIdentifier", "");
                server.accessToken = resource.optString("accessToken", "");
                if (server.accessToken.isEmpty()) {
                    server.accessToken = token;
                }
                server.owned = resource.optBoolean("owned", true);
                server.httpsRequired = resource.optBoolean("httpsRequired", false);
                JSONArray connections = resource.optJSONArray("connections");
                if (connections != null) {
                    for (int j = 0; j < connections.length(); j++) {
                        JSONObject raw = connections.optJSONObject(j);
                        if (raw == null) {
                            continue;
                        }
                        Connection conn = new Connection();
                        conn.uri = normalizeServerUrl(raw.optString("uri", ""));
                        conn.address = raw.optString("address", "");
                        conn.port = raw.optInt("port", 0);
                        conn.local = raw.optBoolean("local", false);
                        conn.relay = raw.optBoolean("relay", false);
                        if (!conn.uri.isEmpty()) {
                            server.connections.add(conn);
                        }
                    }
                }
                servers.add(server);
            }
            return servers;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected server list.", e);
        }
    }

    private static boolean providesServer(String provides) {
        if (provides == null) {
            return false;
        }
        for (String part : provides.split(",")) {
            if ("server".equalsIgnoreCase(part.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ordered list of connection URLs to try for a server: direct local address
     * first, then other local (plex.direct), then remote, then Plex Relay.
     */
    public static List<Connection> candidateConnections(Server server) {
        if (server == null) {
            return new ArrayList<>();
        }
        List<Connection> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Connection conn : server.connections) {
            String uri = normalizeServerUrl(conn.uri);
            if (uri.isEmpty() || !seen.add(uri)) {
                continue;
            }
            Connection copy = new Connection();
            copy.uri = uri;
            copy.address = conn.address;
            copy.port = conn.port;
            copy.local = conn.local;
            copy.relay = conn.relay;
            boolean plainHttp = uri.toLowerCase(Locale.US).startsWith("http://");
            boolean ipv4 = !conn.address.isEmpty() && conn.address.indexOf(':') < 0;
            if (conn.relay) {
                copy.label = "Plex Relay (remote)";
                copy.rank = 4;
            } else if (conn.local) {
                copy.label = "Local network";
                copy.rank = plainHttp ? (ipv4 ? 0 : 1) : 1;
            } else {
                copy.label = "Remote";
                copy.rank = 3;
            }
            candidates.add(copy);

            // Some routers block plex.direct names that point at local IPs.
            // Try the plain local address as a fallback when HTTPS is not required.
            if (conn.local && ipv4 && conn.port > 0 && !server.httpsRequired) {
                String plain = "http://" + conn.address + ":" + conn.port;
                if (seen.add(plain)) {
                    Connection fallback = new Connection();
                    fallback.uri = plain;
                    fallback.address = conn.address;
                    fallback.port = conn.port;
                    fallback.local = true;
                    fallback.label = "Local network";
                    fallback.rank = 2;
                    candidates.add(fallback);
                }
            }
        }
        Collections.sort(candidates, new Comparator<Connection>() {
            @Override
            public int compare(Connection a, Connection b) {
                return Integer.compare(a.rank, b.rank);
            }
        });
        return candidates;
    }

    /** Tries the server's connection URLs in order and returns the first that answers. */
    public static Connected connect(Server server, String fallbackToken, String clientId) {
        if (server == null) {
            return null;
        }
        if (server.accessToken.isEmpty() && fallbackToken != null) {
            server.accessToken = fallbackToken;
        }
        int tried = 0;
        for (Connection candidate : candidateConnections(server)) {
            if (tried >= 6) {
                break;
            }
            tried++;
            try {
                Connected result = new Connected();
                result.server = server;
                result.connection = candidate;
                result.libraries = fetchLibraries(candidate.uri, server.accessToken, clientId);
                return result;
            } catch (Exception ignored) {
                // Try the next connection address.
            }
        }
        return null;
    }

    /**
     * Finds the saved server again on the Plex account and connects to it. This
     * lets a server that is local at home stay reachable when the phone is away.
     * Returns null when the server cannot be reached on any connection.
     */
    public static Connected reconnect(String accountToken, String clientId,
                                      String serverId, String serverName) {
        try {
            for (Server server : getServers(clientId, accountToken)) {
                boolean idMatch = !serverId.isEmpty() && serverId.equals(server.clientIdentifier);
                boolean nameMatch = serverId.isEmpty() && !serverName.isEmpty()
                        && serverName.equals(server.name);
                if (!idMatch && !nameMatch) {
                    continue;
                }
                Connected connected = connect(server, accountToken, clientId);
                if (connected != null) {
                    return connected;
                }
            }
        } catch (Exception ignored) {
            // Account lookup or connection failed; caller shows the error state.
        }
        return null;
    }

    public static List<Library> fetchLibraries(String serverUrl, String token, String clientId)
            throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String text = get(base + "/library/sections", clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            List<Library> libraries = new ArrayList<>();
            for (JSONObject raw : objects(container, "Directory")) {
                String type = raw.optString("type", "").toLowerCase(Locale.US);
                if (!"movie".equals(type) && !"show".equals(type)) {
                    continue;
                }
                Library library = new Library();
                library.key = raw.optString("key", "");
                library.title = raw.optString("title", "Library");
                library.type = type;
                if (!library.key.isEmpty()) {
                    libraries.add(library);
                }
            }
            return libraries;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected library list.", e);
        }
    }

    public static Page fetchSectionItems(String serverUrl, String token, String clientId,
                                         String sectionKey, int start, int size) throws IOException {
        return fetchSectionItems(serverUrl, token, clientId, sectionKey, start, size, "titleSort:asc");
    }

    /**
     * Reads one page of a library. Sort is a Plex sort key such as titleSort:asc
     * (A to Z) or addedAt:desc (recently added first).
     */
    public static Page fetchSectionItems(String serverUrl, String token, String clientId,
                                         String sectionKey, int start, int size, String sort)
            throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String order = sort == null || sort.isEmpty() ? "titleSort:asc" : sort;
        String url = base + "/library/sections/" + Uri.encode(sectionKey) + "/all"
                + "?X-Plex-Container-Start=" + start
                + "&X-Plex-Container-Size=" + size
                + "&sort=" + order;
        String text = get(url, clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            Page page = new Page();
            for (JSONObject raw : objects(container, "Metadata")) {
                Item item = parseItem(raw);
                if (!item.ratingKey.isEmpty()) {
                    page.items.add(item);
                }
            }
            int total = container == null ? 0 : container.optInt("totalSize", 0);
            if (total <= 0) {
                total = start + page.items.size();
            }
            page.totalSize = total;
            return page;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected library list.", e);
        }
    }

    public static List<Item> fetchShowEpisodes(String serverUrl, String token, String clientId,
                                               String ratingKey) throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String text = get(base + "/library/metadata/" + Uri.encode(ratingKey) + "/allLeaves",
                clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            List<Item> episodes = new ArrayList<>();
            for (JSONObject raw : objects(container, "Metadata")) {
                Item item = parseItem(raw);
                if (!item.ratingKey.isEmpty()) {
                    episodes.add(item);
                }
            }
            Collections.sort(episodes, new Comparator<Item>() {
                @Override
                public int compare(Item a, Item b) {
                    int season = Integer.compare(
                            a.seasonIndex < 0 ? Integer.MAX_VALUE : a.seasonIndex,
                            b.seasonIndex < 0 ? Integer.MAX_VALUE : b.seasonIndex);
                    if (season != 0) {
                        return season;
                    }
                    int episode = Integer.compare(
                            a.episodeIndex < 0 ? Integer.MAX_VALUE : a.episodeIndex,
                            b.episodeIndex < 0 ? Integer.MAX_VALUE : b.episodeIndex);
                    if (episode != 0) {
                        return episode;
                    }
                    return a.title.compareToIgnoreCase(b.title);
                }
            });
            return episodes;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected episode list.", e);
        }
    }

    public static Item fetchItem(String serverUrl, String token, String clientId, String ratingKey)
            throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String text = get(base + "/library/metadata/" + Uri.encode(ratingKey), clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            for (JSONObject raw : objects(container, "Metadata")) {
                Item item = parseItem(raw);
                if (!item.ratingKey.isEmpty()) {
                    return item;
                }
            }
            throw new IOException("Plex did not return details for this item.");
        } catch (JSONException e) {
            throw new IOException("Plex returned unexpected item details.", e);
        }
    }

    public static List<Item> search(String serverUrl, String token, String clientId, String query)
            throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String url = base + "/hubs/search?query=" + Uri.encode(query) + "&limit=20";
        String text = get(url, clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            List<Item> results = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (JSONObject hub : objects(container, "Hub")) {
                String hubType = hub.optString("type", "").toLowerCase(Locale.US);
                if (!"movie".equals(hubType) && !"show".equals(hubType) && !"episode".equals(hubType)) {
                    continue;
                }
                for (JSONObject raw : objects(hub, "Metadata")) {
                    Item item = parseItem(raw);
                    if (item.type.isEmpty()) {
                        item.type = hubType;
                    }
                    if (item.type.isEmpty() || !"movie".equals(item.type)
                            && !"show".equals(item.type) && !"episode".equals(item.type)) {
                        continue;
                    }
                    if (!item.ratingKey.isEmpty() && seen.add(item.ratingKey)) {
                        results.add(item);
                        if (results.size() >= 36) {
                            return results;
                        }
                    }
                }
            }
            return results;
        } catch (JSONException e) {
            throw new IOException("Plex returned unexpected search results.", e);
        }
    }

    /**
     * Items the Plex server says are in progress, such as episodes started on a TV
     * or another phone. Each item carries the server's saved position.
     */
    public static List<Item> fetchOnDeck(String serverUrl, String token, String clientId)
            throws IOException {
        String base = normalizeServerUrl(serverUrl);
        String text = get(base + "/library/onDeck", clientId, token);
        try {
            JSONObject root = new JSONObject(text);
            JSONObject container = root.optJSONObject("MediaContainer");
            List<Item> items = new ArrayList<>();
            for (JSONObject raw : objects(container, "Metadata")) {
                Item item = parseItem(raw);
                if (!item.ratingKey.isEmpty()) {
                    items.add(item);
                    if (items.size() >= 40) {
                        break;
                    }
                }
            }
            return items;
        } catch (JSONException e) {
            throw new IOException("Plex returned an unexpected Continue watching list.", e);
        }
    }

    /**
     * Marks an item watched or unwatched on the Plex server, so a TV and the phone
     * share the same watched state.
     */
    public static boolean markWatched(String serverUrl, String token, String clientId,
                                      String ratingKey, boolean watched) throws IOException {
        if (ratingKey == null || ratingKey.isEmpty()) {
            return false;
        }
        String base = normalizeServerUrl(serverUrl);
        String url = base + (watched ? "/:/scrobble" : "/:/unscrobble")
                + "?identifier=com.plexapp.plugins.library&key=" + Uri.encode(ratingKey);
        return isSuccess(getStatus(url, clientId, token));
    }

    /**
     * Tells the Plex server where playback is. State is playing, paused, or stopped.
     * Plex uses this to update Continue watching for every Plex app on the account.
     */
    public static boolean reportProgress(String serverUrl, String token, String clientId,
                                         String ratingKey, String state, long positionMs,
                                         long durationMs) throws IOException {
        if (ratingKey == null || ratingKey.isEmpty()) {
            return false;
        }
        String base = normalizeServerUrl(serverUrl);
        String playState = state == null || state.isEmpty() ? "playing" : state;
        long time = Math.max(0L, positionMs);
        long duration = Math.max(0L, durationMs);
        String url = base + "/:/timeline?ratingKey=" + Uri.encode(ratingKey)
                + "&key=" + Uri.encode("/library/metadata/" + ratingKey)
                + "&state=" + Uri.encode(playState)
                + "&time=" + time
                + "&duration=" + duration
                + "&identifier=com.plexapp.plugins.library&hasMDE=1";
        return isSuccess(getStatus(url, clientId, token));
    }

    public static String normalizeServerUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return "";
        }
        if (value.startsWith("//")) {
            value = "https:" + value;
        } else if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "http://" + value;
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public static String imageUrl(String serverUrl, String path) {
        if (path == null || path.isEmpty() || serverUrl == null || serverUrl.isEmpty()) {
            return "";
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        return normalizeServerUrl(serverUrl) + (path.startsWith("/") ? path : "/" + path);
    }

    public static String playUrl(String serverUrl, Part part) {
        if (part == null || part.key.isEmpty()) {
            return "";
        }
        String base = normalizeServerUrl(serverUrl)
                + (part.key.startsWith("/") ? part.key : "/" + part.key);
        try {
            return Uri.parse(base).buildUpon().appendQueryParameter("download", "0").build().toString();
        } catch (Exception e) {
            return base;
        }
    }

    /**
     * Download address for a subtitle stream. Plex sends text subtitles as SRT
     * when asked with encoding and format.
     */
    public static String subtitleUrl(String serverUrl, Stream stream) {
        if (stream == null || serverUrl == null || serverUrl.isEmpty()) {
            return "";
        }
        String path = stream.key == null ? "" : stream.key.trim();
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        if (!path.startsWith("/library/streams/")) {
            if (stream.id == null || stream.id.isEmpty()) {
                return "";
            }
            path = "/library/streams/" + stream.id;
        }
        return normalizeServerUrl(serverUrl) + path + "?encoding=utf-8&format=srt";
    }

    private static Item parseItem(JSONObject raw) {
        Item item = new Item();
        item.ratingKey = raw.optString("ratingKey", "");
        item.key = raw.optString("key", "");
        item.type = raw.optString("type", "").toLowerCase(Locale.US);
        item.title = raw.optString("title", "");
        item.showTitle = raw.optString("grandparentTitle", "");
        item.showKey = raw.optString("grandparentRatingKey", "");
        item.parentTitle = raw.optString("parentTitle", "");
        item.summary = raw.optString("summary", "");
        item.thumb = raw.optString("thumb", "");
        item.art = raw.optString("art", "");
        item.year = raw.optString("year", "");
        item.seasonIndex = raw.has("parentIndex") ? raw.optInt("parentIndex", -1) : -1;
        item.episodeIndex = raw.has("index") ? raw.optInt("index", -1) : -1;
        item.durationMs = raw.optLong("duration", 0);
        item.addedAt = raw.optLong("addedAt", 0L);
        item.viewCount = raw.optInt("viewCount", 0);
        item.viewOffsetMs = raw.optLong("viewOffset", 0L);
        item.lastViewedAt = raw.optLong("lastViewedAt", 0L);
        for (JSONObject media : objects(raw, "Media")) {
            String container = media.optString("container", "");
            String videoCodec = media.optString("videoCodec", "");
            String audioCodec = media.optString("audioCodec", "");
            long duration = media.optLong("duration", item.durationMs);
            for (JSONObject partRaw : objects(media, "Part")) {
                Part part = new Part();
                part.key = partRaw.optString("key", "");
                part.container = container;
                part.videoCodec = videoCodec;
                part.audioCodec = audioCodec;
                part.durationMs = duration;
                for (JSONObject streamRaw : objects(partRaw, "Stream")) {
                    Stream stream = new Stream();
                    stream.id = streamRaw.optString("id", "");
                    stream.streamType = streamRaw.optInt("streamType", 0);
                    stream.index = streamRaw.has("index") ? streamRaw.optInt("index", -1) : -1;
                    stream.codec = streamRaw.optString("codec", "");
                    stream.languageCode = streamRaw.optString("languageCode", "");
                    stream.language = streamRaw.optString("language", "");
                    stream.title = streamRaw.optString("title", "");
                    stream.displayTitle = streamRaw.optString("extendedDisplayTitle", "");
                    if (stream.displayTitle.isEmpty()) {
                        stream.displayTitle = streamRaw.optString("displayTitle", "");
                    }
                    stream.key = streamRaw.optString("key", "");
                    stream.selected = streamRaw.optBoolean("selected", false)
                            || "1".equals(streamRaw.optString("selected", ""));
                    stream.forced = streamRaw.optBoolean("forced", false)
                            || "1".equals(streamRaw.optString("forced", ""));
                    stream.channels = streamRaw.optInt("channels", 0);
                    if (stream.streamType == 1 || stream.streamType == 2 || stream.streamType == 3) {
                        part.streams.add(stream);
                    }
                }
                if (!part.key.isEmpty()) {
                    item.parts.add(part);
                }
            }
        }
        return item;
    }

    /** Reads arrays even when Plex returns a single object instead of a list. */
    private static List<JSONObject> objects(JSONObject parent, String key) {
        List<JSONObject> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        JSONArray array = parent.optJSONArray(key);
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object != null) {
                    result.add(object);
                }
            }
        } else {
            JSONObject single = parent.optJSONObject(key);
            if (single != null) {
                result.add(single);
            }
        }
        return result;
    }

    private static HttpURLConnection open(String url, String clientId, String token) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(14000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("X-Plex-Product", PRODUCT);
        connection.setRequestProperty("X-Plex-Version", VERSION);
        connection.setRequestProperty("X-Plex-Client-Identifier", clientId == null ? "" : clientId);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        if (token != null && !token.isEmpty()) {
            connection.setRequestProperty("X-Plex-Token", token);
        }
        return connection;
    }

    private static boolean isSuccess(int status) {
        return status >= 200 && status < 300;
    }

    /** Reads only the HTTP status, for Plex calls that can return an empty body. */
    private static int getStatus(String url, String clientId, String token) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = open(url, clientId, token);
            connection.setRequestMethod("GET");
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            if (stream != null) {
                try {
                    readAll(stream);
                } catch (IOException ignored) {
                    // The status is what matters for these calls.
                }
            }
            return code;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String get(String url, String clientId, String token) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = open(url, clientId, token);
            connection.setRequestMethod("GET");
            return readResponse(connection);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readResponse(HttpURLConnection connection) throws IOException {
        int code = connection.getResponseCode();
        InputStream stream = code >= 200 && code < 300
                ? connection.getInputStream()
                : connection.getErrorStream();
        String text = stream == null ? "" : readAll(stream);
        if (code < 200 || code >= 300) {
            throw new IOException("Plex returned HTTP " + code + ".");
        }
        if (text.isEmpty()) {
            throw new IOException("Plex returned an empty response.");
        }
        return text;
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
