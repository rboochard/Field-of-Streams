package com.streamfinder.app;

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
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Reads live and upcoming games from ESPN's public scoreboard endpoints.
 * The endpoints are undocumented and can change without notice.
 */
public final class SportsClient {
    private SportsClient() {}

    private static final String USER_AGENT = "FieldOfStreams/" + PlexClient.VERSION + " (Android)";
    private static final long WINDOW_PAST_MS = 4L * 24 * 60 * 60 * 1000;
    private static final long WINDOW_FUTURE_MS = 8L * 24 * 60 * 60 * 1000;
    /** Team schedules keep games that ended up to 6 hours ago, so the widget can show final scores. */
    private static final long RECENT_FINAL_WINDOW_MS = 6L * 60 * 60 * 1000;

    public static final class League {
        public final String label;
        public final String path;

        League(String label, String path) {
            this.label = label;
            this.path = path;
        }
    }

    public static final List<League> LEAGUES = Collections.unmodifiableList(Arrays.asList(
            new League("NFL", "football/nfl"),
            new League("NBA", "basketball/nba"),
            new League("NHL", "hockey/nhl"),
            new League("MLB", "baseball/mlb"),
            new League("College Football", "football/college-football"),
            new League("College Basketball", "basketball/mens-college-basketball"),
            new League("Premier League", "soccer/eng.1"),
            new League("LaLiga", "soccer/esp.1"),
            new League("Serie A", "soccer/ita.1"),
            new League("Bundesliga", "soccer/ger.1"),
            new League("Ligue 1", "soccer/fra.1"),
            new League("Champions League", "soccer/uefa.champions"),
            new League("Europa League", "soccer/uefa.europa"),
            new League("Conference League", "soccer/uefa.europa.conf"),
            new League("MLS", "soccer/usa.1"),
            new League("Liga MX", "soccer/mex.1"),
            new League("Primeira Liga", "soccer/por.1"),
            new League("Eredivisie", "soccer/ned.1"),
            new League("Scottish Premiership", "soccer/sco.1"),
            new League("EFL Championship", "soccer/eng.2"),
            new League("Super Lig", "soccer/tur.1"),
            new League("Belgian Pro League", "soccer/bel.1"),
            new League("Austrian Bundesliga", "soccer/aut.1"),
            new League("Swiss Super League", "soccer/sui.1"),
            new League("Brazil Serie A", "soccer/bra.1"),
            new League("Argentina Liga", "soccer/arg.1"),
            new League("Saudi Pro League", "soccer/ksa.1"),
            new League("NWSL", "soccer/usa.nwsl"),
            new League("Women's Super League", "soccer/eng.w.1"),
            new League("FIFA World Cup", "soccer/fifa.world"),
            new League("FIFA Women's World Cup", "soccer/fifa.wwc")
    ));

    public static final class Team {
        public String id = "";
        public String name = "";
        public String abbreviation = "";
        public String logo = "";
        public String leagueLabel = "";
        public String leaguePath = "";
    }

    public static final class Event {
        public String leagueLabel = "";
        public String leaguePath = "";
        public String id = "";
        public String state = "pre";
        public String statusLabel = "";
        public String shortDetail = "";
        public long startMillis;
        public String homeName = "";
        public String awayName = "";
        public String homeId = "";
        public String awayId = "";
        public String homeAbbr = "";
        public String awayAbbr = "";
        public String homeScore = "";
        public String awayScore = "";
        public String homeRecord = "";
        public String awayRecord = "";
        public String homeLogo = "";
        public String awayLogo = "";
        public boolean homeWinner;
        public boolean awayWinner;
        /** When the widget first saw this game as final, for showing final scores for a few hours. */
        public long finalSeenMillis;
        public final List<String> broadcasts = new ArrayList<>();
        public final List<ServiceCatalog.Service> watchServices = new ArrayList<>();

        public boolean isLive() {
            return "in".equals(state);
        }

        public boolean isFinal() {
            return "post".equals(state);
        }
    }

    /** Returns events for all leagues. Fails only when every league request fails. */
    public static List<Event> fetchAll() throws IOException {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, LEAGUES.size()));
        List<Future<List<Event>>> futures = new ArrayList<>();
        try {
            for (final League league : LEAGUES) {
                futures.add(pool.submit(() -> fetchLeague(league)));
            }
            List<Event> all = new ArrayList<>();
            int failures = 0;
            for (Future<List<Event>> future : futures) {
                try {
                    all.addAll(future.get(22, TimeUnit.SECONDS));
                } catch (Exception e) {
                    failures++;
                }
            }
            if (all.isEmpty() && failures == futures.size()) {
                throw new IOException("Could not load sports scores.");
            }
            return all;
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<Event> fetchLeague(League league) throws IOException {
        if (league.path.startsWith("soccer/")) {
            return fetchSoccerLeagueWindow(league);
        }
        String url = "https://site.api.espn.com/apis/site/v2/sports/" + league.path + "/scoreboard";
        String text = fetchText(url);
        try {
            JSONObject root = new JSONObject(text);
            JSONArray rawEvents = root.optJSONArray("events");
            List<Event> events = new ArrayList<>();
            if (rawEvents == null) {
                return events;
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < rawEvents.length(); i++) {
                JSONObject raw = rawEvents.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                Event event = parseEvent(raw, league);
                if (event == null) {
                    continue;
                }
                if (!"in".equals(event.state)
                        && (event.startMillis < now - WINDOW_PAST_MS
                        || event.startMillis > now + WINDOW_FUTURE_MS)) {
                    continue;
                }
                events.add(event);
            }
            sortEvents(events);
            return events;
        } catch (JSONException e) {
            throw new IOException("Sports service sent an unexpected response.", e);
        }
    }

    private static String monthParam(YearMonth month) {
        return String.format(Locale.US, "%04d%02d", month.getYear(), month.getMonthValue());
    }

    /** Soccer scoreboards only show today by default, so read the current month for the next 8 days. */
    private static List<Event> fetchSoccerLeagueWindow(League league) throws IOException {
        long now = System.currentTimeMillis();
        long windowEnd = now + WINDOW_FUTURE_MS;
        YearMonth current = YearMonth.now();
        List<YearMonth> months = new ArrayList<>();
        months.add(current);
        if (current.lengthOfMonth() - java.time.LocalDate.now().getDayOfMonth() < 8) {
            months.add(current.plusMonths(1));
        }
        List<Event> events = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int failures = 0;
        for (YearMonth month : months) {
            String url = "https://site.api.espn.com/apis/site/v2/sports/" + league.path
                    + "/scoreboard?dates=" + monthParam(month);
            try {
                JSONObject root = new JSONObject(fetchText(url));
                JSONArray rawEvents = root.optJSONArray("events");
                if (rawEvents == null) {
                    continue;
                }
                for (int i = 0; i < rawEvents.length(); i++) {
                    JSONObject raw = rawEvents.optJSONObject(i);
                    if (raw == null) {
                        continue;
                    }
                    Event event = parseEvent(raw, league);
                    if (event == null || !seen.add(event.id)) {
                        continue;
                    }
                    if (!"in".equals(event.state)
                            && (event.startMillis < now - WINDOW_PAST_MS
                            || event.startMillis > windowEnd)) {
                        continue;
                    }
                    events.add(event);
                }
            } catch (Exception e) {
                failures++;
            }
        }
        if (events.isEmpty() && failures == months.size()) {
            throw new IOException("Could not load soccer schedule.");
        }
        sortEvents(events);
        while (events.size() > 16) {
            events.remove(events.size() - 1);
        }
        return events;
    }

    /** Upcoming fixtures for one soccer league over the next two months. */
    public static List<Event> fetchLeagueUpcoming(League league) throws IOException {
        if (league == null) {
            return new ArrayList<>();
        }
        long now = System.currentTimeMillis();
        long windowEnd = now + 60L * 24 * 60 * 60 * 1000;
        YearMonth start = YearMonth.now();
        List<Event> events = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int failures = 0;
        for (int offset = 0; offset <= 1; offset++) {
            YearMonth month = start.plusMonths(offset);
            String url = "https://site.api.espn.com/apis/site/v2/sports/" + league.path
                    + "/scoreboard?dates=" + monthParam(month);
            try {
                JSONObject root = new JSONObject(fetchText(url));
                JSONArray rawEvents = root.optJSONArray("events");
                if (rawEvents == null) {
                    continue;
                }
                for (int i = 0; i < rawEvents.length(); i++) {
                    JSONObject raw = rawEvents.optJSONObject(i);
                    if (raw == null) {
                        continue;
                    }
                    Event event = parseEvent(raw, league);
                    if (event == null || !seen.add(event.id)) {
                        continue;
                    }
                    if (event.isFinal()) {
                        if (event.startMillis < now - RECENT_FINAL_WINDOW_MS) {
                            continue;
                        }
                    } else if (!event.isLive() && (event.startMillis < now - 3L * 60 * 60 * 1000
                            || event.startMillis > windowEnd)) {
                        continue;
                    }
                    events.add(event);
                }
            } catch (Exception e) {
                failures++;
            }
        }
        if (events.isEmpty() && failures == 2) {
            throw new IOException("Could not load soccer schedule.");
        }
        sortEvents(events);
        return events;
    }

    /** Returns the teams for every league. Fails only when every league request fails. */
    public static List<Team> fetchAllTeams() throws IOException {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, LEAGUES.size()));
        List<Future<List<Team>>> futures = new ArrayList<>();
        try {
            for (final League league : LEAGUES) {
                futures.add(pool.submit(() -> fetchTeams(league)));
            }
            List<Team> all = new ArrayList<>();
            int failures = 0;
            for (Future<List<Team>> future : futures) {
                try {
                    all.addAll(future.get(22, TimeUnit.SECONDS));
                } catch (Exception e) {
                    failures++;
                }
            }
            if (all.isEmpty() && failures == futures.size()) {
                throw new IOException("Could not load teams.");
            }
            return all;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Returns the teams for one league. */
    public static List<Team> fetchTeams(League league) throws IOException {
        String url = "https://site.api.espn.com/apis/site/v2/sports/" + league.path + "/teams";
        String text = fetchText(url);
        try {
            JSONObject root = new JSONObject(text);
            JSONArray leagues = null;
            JSONArray sports = root.optJSONArray("sports");
            if (sports != null && sports.length() > 0) {
                JSONObject sport = sports.optJSONObject(0);
                if (sport != null) {
                    leagues = sport.optJSONArray("leagues");
                }
            }
            if (leagues == null) {
                leagues = root.optJSONArray("leagues");
            }
            List<Team> teams = new ArrayList<>();
            if (leagues == null || leagues.length() == 0) {
                return teams;
            }
            JSONObject leagueObject = leagues.optJSONObject(0);
            JSONArray rawTeams = leagueObject == null ? null : leagueObject.optJSONArray("teams");
            if (rawTeams == null) {
                return teams;
            }
            for (int i = 0; i < rawTeams.length(); i++) {
                JSONObject entry = rawTeams.optJSONObject(i);
                JSONObject team = entry == null ? null : entry.optJSONObject("team");
                if (team == null) {
                    continue;
                }
                Team item = new Team();
                item.id = team.optString("id", "");
                item.name = team.optString("displayName", team.optString("name", ""));
                item.abbreviation = team.optString("abbreviation", "");
                item.leagueLabel = league.label;
                item.leaguePath = league.path;
                JSONArray logos = team.optJSONArray("logos");
                if (logos != null && logos.length() > 0) {
                    JSONObject logo = logos.optJSONObject(0);
                    if (logo != null) {
                        item.logo = logo.optString("href", "");
                    }
                }
                if (item.id.isEmpty()) {
                    item.id = team.optString("uid", "");
                }
                if (!item.id.isEmpty() && !item.name.isEmpty()) {
                    teams.add(item);
                }
            }
            Collections.sort(teams, new Comparator<Team>() {
                @Override
                public int compare(Team a, Team b) {
                    return a.name.compareToIgnoreCase(b.name);
                }
            });
            return teams;
        } catch (JSONException e) {
            throw new IOException("Sports service sent an unexpected team list.", e);
        }
    }

    /** Returns the upcoming games for one team, including live games. */
    public static List<Event> fetchTeamSchedule(League league, String teamId) throws IOException {
        if (league == null || teamId == null || teamId.isEmpty()) {
            return new ArrayList<>();
        }
        if (league.path.startsWith("soccer/")) {
            List<Event> upcoming = fetchLeagueUpcoming(league);
            List<Event> mine = new ArrayList<>();
            for (Event event : upcoming) {
                if (teamId.equals(event.homeId) || teamId.equals(event.awayId)) {
                    mine.add(event);
                }
            }
            return mine;
        }
        String url = "https://site.api.espn.com/apis/site/v2/sports/" + league.path
                + "/teams/" + teamId + "/schedule";
        String text = fetchText(url);
        try {
            JSONObject root = new JSONObject(text);
            JSONArray rawEvents = root.optJSONArray("events");
            List<Event> events = new ArrayList<>();
            if (rawEvents == null) {
                return events;
            }
            long now = System.currentTimeMillis();
            long windowEnd = now + 60L * 24 * 60 * 60 * 1000;
            for (int i = 0; i < rawEvents.length(); i++) {
                JSONObject raw = rawEvents.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                Event event = parseEvent(raw, league);
                if (event == null) {
                    continue;
                }
                boolean live = event.isLive();
                if (event.isFinal()) {
                    if (event.startMillis < now - RECENT_FINAL_WINDOW_MS) {
                        continue;
                    }
                } else if (!live && (event.startMillis < now - 3L * 60 * 60 * 1000
                        || event.startMillis > windowEnd)) {
                    continue;
                }
                events.add(event);
            }
            sortEvents(events);
            // The team schedule has no scores and puts the game state inside
            // the competition. Add live games from the league scoreboard,
            // which has the live state and the scores.
            try {
                List<Event> scoreboard = fetchLeague(league);
                List<Event> liveGames = new ArrayList<>();
                Set<String> liveIds = new HashSet<>();
                for (Event live : scoreboard) {
                    if (live == null || !live.isLive()) {
                        continue;
                    }
                    if (!teamId.equals(live.homeId) && !teamId.equals(live.awayId)) {
                        continue;
                    }
                    liveIds.add(live.id);
                    liveGames.add(live);
                }
                if (!liveIds.isEmpty()) {
                    // Replace the schedule copy with the scoreboard copy, which has the scores.
                    for (int i = events.size() - 1; i >= 0; i--) {
                        Event event = events.get(i);
                        if (event != null && liveIds.contains(event.id)) {
                            events.remove(i);
                        }
                    }
                    events.addAll(liveGames);
                    sortEvents(events);
                }
            } catch (Exception ignored) {
                // Upcoming games still show when the scoreboard fails.
            }
            return events;
        } catch (JSONException e) {
            throw new IOException("Sports service sent an unexpected schedule.", e);
        }
    }

    private static void sortEvents(List<Event> events) {
        Collections.sort(events, new Comparator<Event>() {
            @Override
            public int compare(Event a, Event b) {
                int groupA = "in".equals(a.state) ? 0 : "pre".equals(a.state) ? 1 : 2;
                int groupB = "in".equals(b.state) ? 0 : "pre".equals(b.state) ? 1 : 2;
                if (groupA != groupB) {
                    return Integer.compare(groupA, groupB);
                }
                if (groupA == 2) {
                    return Long.compare(b.startMillis, a.startMillis);
                }
                return Long.compare(a.startMillis, b.startMillis);
            }
        });
    }

    private static String fetchText(String url) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(14000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new IOException("Sports service returned HTTP " + code + ".");
            }
            return text;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static Event parseEvent(JSONObject raw, League league) {
        Event event = new Event();
        event.leagueLabel = league.label;
        event.leaguePath = league.path;
        event.id = raw.optString("id", "");
        event.startMillis = parseTime(raw.optString("date", ""));

        JSONArray competitions = raw.optJSONArray("competitions");
        JSONObject competition = competitions != null && competitions.length() > 0
                ? competitions.optJSONObject(0) : null;
        if (competition == null) {
            return null;
        }

        // The scoreboard puts the state on the event; the team schedule puts it
        // on the competition.
        JSONObject status = raw.optJSONObject("status");
        if (status == null) {
            status = competition.optJSONObject("status");
        }
        JSONObject statusType = status != null ? status.optJSONObject("type") : null;
        if (statusType != null) {
            event.state = statusType.optString("state", "pre").toLowerCase(Locale.US);
            event.statusLabel = statusType.optString("description", "");
            event.shortDetail = statusType.optString("shortDetail",
                    statusType.optString("detail", ""));
        }

        JSONArray competitors = competition.optJSONArray("competitors");
        if (competitors != null) {
            for (int i = 0; i < competitors.length(); i++) {
                JSONObject competitor = competitors.optJSONObject(i);
                if (competitor == null) {
                    continue;
                }
                JSONObject team = competitor.optJSONObject("team");
                if (team == null) {
                    continue;
                }
                String side = competitor.optString("homeAway", "");
                String name = team.optString("displayName", team.optString("shortDisplayName", ""));
                String abbr = team.optString("abbreviation", "");
                String teamId = team.optString("id", "");
                String score = scoreText(competitor);
                String logo = team.optString("logo", "");
                if (logo.isEmpty()) {
                    JSONArray logos = team.optJSONArray("logos");
                    if (logos != null && logos.length() > 0) {
                        JSONObject logoObject = logos.optJSONObject(0);
                        if (logoObject != null) {
                            logo = logoObject.optString("href", "");
                        }
                    }
                }
                boolean winner = competitor.optBoolean("winner", false);
                String record = "";
                JSONArray records = competitor.optJSONArray("records");
                if (records != null && records.length() > 0) {
                    JSONObject first = records.optJSONObject(0);
                    if (first != null) {
                        record = first.optString("summary", "");
                    }
                }
                if ("home".equals(side)) {
                    event.homeName = name;
                    event.homeAbbr = abbr;
                    event.homeId = teamId;
                    event.homeScore = score;
                    event.homeRecord = record;
                    event.homeLogo = logo;
                    event.homeWinner = winner;
                } else if ("away".equals(side)) {
                    event.awayName = name;
                    event.awayAbbr = abbr;
                    event.awayId = teamId;
                    event.awayScore = score;
                    event.awayRecord = record;
                    event.awayLogo = logo;
                    event.awayWinner = winner;
                }
            }
        }
        if (event.homeName.isEmpty() || event.awayName.isEmpty()) {
            return null;
        }

        Set<String> broadcastNames = new LinkedHashSet<>();
        Set<String> serviceNames = new LinkedHashSet<>();
        JSONArray broadcasts = competition.optJSONArray("broadcasts");
        if (broadcasts != null) {
            for (int i = 0; i < broadcasts.length(); i++) {
                JSONObject broadcast = broadcasts.optJSONObject(i);
                if (broadcast == null) {
                    continue;
                }
                List<String> names = new ArrayList<>();
                JSONArray nameArray = broadcast.optJSONArray("names");
                if (nameArray != null) {
                    for (int j = 0; j < nameArray.length(); j++) {
                        names.add(nameArray.optString(j, "").trim());
                    }
                }
                JSONObject media = broadcast.optJSONObject("media");
                if (names.isEmpty() && media != null) {
                    names.add(media.optString("shortName", "").trim());
                }
                for (String name : names) {
                    if (name.isEmpty()) {
                        continue;
                    }
                    broadcastNames.add(name);
                    ServiceCatalog.Service service = ServiceCatalog.serviceForBroadcast(name);
                    if (service != null && serviceNames.add(service.name)) {
                        event.watchServices.add(service);
                    }
                }
            }
        }
        event.broadcasts.addAll(broadcastNames);
        return event;
    }

    /** Score text from a scoreboard value or a team schedule score object. */
    private static String scoreText(JSONObject competitor) {
        if (competitor == null) {
            return "";
        }
        Object raw = competitor.opt("score");
        if (raw instanceof JSONObject) {
            JSONObject object = (JSONObject) raw;
            String display = object.optString("displayValue", "").trim();
            if (!display.isEmpty()) {
                return display;
            }
            return object.optString("value", "").trim();
        }
        return competitor.optString("score", "").trim();
    }

    private static long parseTime(String value) {
        if (value == null || value.trim().isEmpty()) {
            return System.currentTimeMillis();
        }
        String text = value.trim();
        try {
            return Instant.parse(text).toEpochMilli();
        } catch (Exception ignored) {
            // Fall back to fixed patterns below for Android versions with stricter parsing.
        }
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm'Z'",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mmZ"
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date parsed = format.parse(text);
                if (parsed != null) {
                    return parsed.getTime();
                }
            } catch (Exception ignored) {
                // Try the next pattern.
            }
        }
        return System.currentTimeMillis();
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
