package com.streamfinder.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Sports tab: live scores, upcoming games, and official watch links from ESPN data. */
final class SportsPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MENU_NONE = 0;
    private static final int MENU_LEAGUE = 1;
    private static final int MENU_TEAM = 2;
    private static final int LIST_MAIN = 0;
    private static final int LIST_MY = 1;
    private static final int LIST_TEAM = 2;
    private static final int MAX_MY_GAMES = 15;
    private static final int REQUEST_NOTIFY = 4101;
    private static final long LIVE_REFRESH_MS = 30000L;
    private static final String PREF_MY_SERVICES = "sports_my_services";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final ExecutorService pool;
    private final Handler main;
    private final ImageLoader images = ImageLoader.get();
    private final LinearLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;

    private final List<SportsClient.Event> events = new ArrayList<>();
    private boolean loading = false;
    private boolean loaded = false;
    private String error = null;
    private boolean eventsFromCache = false;
    private int seq = 0;

    // Menu state
    private int openMenu = MENU_NONE;
    private String selectedLeague = "";
    private String selectedTeamId = "";
    private String selectedTeamName = "";
    private final Map<String, List<SportsClient.Team>> teamCache = new HashMap<>();
    private final Set<String> teamsLoading = new HashSet<>();
    private final Map<String, String> teamErrors = new HashMap<>();
    private final List<SportsClient.Event> teamEvents = new ArrayList<>();
    private boolean teamLoading = false;
    private String teamError = "";
    private boolean teamGamesFromCache = false;
    private int teamSeq = 0;

    // My teams view: upcoming games for the favorite teams picked in Favorites.
    private boolean myTeamsView = false;
    private final List<Favorites.Team> favTeams = new ArrayList<>();
    private final List<SportsClient.Event> myGames = new ArrayList<>();
    private boolean myGamesLoading = false;
    private String myGamesError = "";
    private boolean myGamesFromCache = false;
    private int myGamesSeq = 0;
    private String favTeamsKey = "";
    private String reminderSignature = "";
    private TextView teamAlertsCheckedView;

    // Live score auto-refresh while the Sports tab is on screen.
    private boolean liveRefreshEnabled = false;
    private boolean silentRefreshing = false;
    private long lastLoadAt = 0L;
    private boolean myServicesOnly = false;
    private String servicesKey = "";

    SportsPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main,
               final Runnable onAbout) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;
        myServicesOnly = prefs.getBoolean(PREF_MY_SERVICES, false);

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        header.addView(Ui.headerTitle(activity, "Sports"), new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refreshButton = Ui.button(activity, "Refresh", 12, Ui.BTN_SECONDARY);
        refreshButton.setContentDescription("Refresh sports");
        refreshButton.setOnClickListener(v -> refresh());
        header.addView(refreshButton, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView about = Ui.infoButton(activity, v -> onAbout.run());
        LinearLayout.LayoutParams aboutParams = new LinearLayout.LayoutParams(dp(Ui.BTN_HEIGHT), dp(Ui.BTN_HEIGHT));
        aboutParams.leftMargin = dp(8);
        header.addView(about, aboutParams);
        root.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(28));
        scroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        render();
    }

    View getView() {
        return root;
    }

    void onShown() {
        liveRefreshEnabled = true;
        if (!loaded && !loading) {
            load();
        }
        boolean changed = reloadFavTeams();
        if (myTeamsView && changed && !myGamesLoading) {
            myGames.clear();
            myGamesError = "";
            myGamesFromCache = false;
            loadMyTeamsGames();
        }
        // Team game alerts check at most once an hour when the Sports tab opens.
        if (TeamAlerts.isOn(activity) && !favTeams.isEmpty()
                && System.currentTimeMillis() - TeamAlerts.lastChecked(activity) > 60L * 60 * 1000) {
            checkTeamAlertsNow();
        }
        // A reminder or the marked services may have changed while the app was in the background.
        String services = WatchAlerts.myServices(prefs).toString();
        if (!services.equals(servicesKey)) {
            servicesKey = services;
            render(true);
        }
        if (!currentReminderSignature().equals(reminderSignature)) {
            render(true);
        }
        scheduleLiveRefresh();
    }

    /** Stops the live score timer while another tab or the Plex screen covers Sports. */
    void onHidden() {
        liveRefreshEnabled = false;
        main.removeCallbacks(liveRefreshTick);
    }

    private final Runnable liveRefreshTick = new Runnable() {
        @Override
        public void run() {
            if (!liveRefreshEnabled || silentRefreshing || !hasLiveGames()) {
                return;
            }
            refreshLive();
        }
    };

    /** True when the list on screen has at least one live game. */
    private boolean hasLiveGames() {
        if (myTeamsView) {
            for (SportsClient.Event event : myGames) {
                if (event.isLive()) {
                    return true;
                }
            }
            return false;
        }
        if (!selectedTeamId.isEmpty()) {
            for (SportsClient.Event event : teamEvents) {
                if (event.isLive()) {
                    return true;
                }
            }
            return false;
        }
        for (SportsClient.Event event : events) {
            if (!event.isLive()) {
                continue;
            }
            if (selectedLeague.isEmpty() || selectedLeague.equals(event.leagueLabel)) {
                return true;
            }
        }
        return false;
    }

    /** Starts or restarts the timer that refreshes live scores every 30 seconds. */
    private void scheduleLiveRefresh() {
        main.removeCallbacks(liveRefreshTick);
        if (!liveRefreshEnabled || !hasLiveGames()) {
            return;
        }
        if (loading || teamLoading || myGamesLoading || silentRefreshing) {
            return; // The running load asks again when it ends.
        }
        long since = SystemClock.elapsedRealtime() - lastLoadAt;
        long delay = since >= LIVE_REFRESH_MS ? 1200L : LIVE_REFRESH_MS - since;
        main.postDelayed(liveRefreshTick, Math.max(1200L, delay));
    }

    /** Reloads the scores on screen without showing the loading card. */
    private void refreshLive() {
        if (myTeamsView) {
            loadMyTeamsGames(true);
        } else if (!selectedTeamId.isEmpty()) {
            SportsClient.League league = leagueForLabel(selectedLeague);
            if (league == null) {
                scheduleLiveRefresh();
                return;
            }
            loadTeamSchedule(league, selectedTeamId, true);
        } else {
            load(true);
        }
    }

    /** A short text that changes when a saved game reminder changes. */
    private String currentReminderSignature() {
        StringBuilder key = new StringBuilder();
        for (GameReminders.Reminder reminder : GameReminders.load(activity)) {
            key.append(reminder.key).append(':').append(reminder.leadMinutes).append(';');
        }
        return key.toString();
    }

    private void refresh() {
        if (myTeamsView) {
            reloadFavTeams();
            loadMyTeamsGames();
        } else {
            load();
        }
    }

    /** Reloads favorite teams from storage. Returns true when the list changed. */
    private boolean reloadFavTeams() {
        favTeams.clear();
        favTeams.addAll(Favorites.loadTeams(prefs));
        StringBuilder key = new StringBuilder();
        for (Favorites.Team team : favTeams) {
            key.append(team.key()).append(';');
        }
        String next = key.toString();
        if (next.equals(favTeamsKey)) {
            return false;
        }
        favTeamsKey = next;
        return true;
    }

    private void loadMyTeamsGames() {
        loadMyTeamsGames(false);
    }

    private void loadMyTeamsGames(final boolean quiet) {
        if (quiet) {
            if (silentRefreshing || myGamesLoading) {
                scheduleLiveRefresh();
                return;
            }
            silentRefreshing = true;
        } else {
            silentRefreshing = false;
            myGamesSeq++;
        }
        final int mySeq = myGamesSeq;
        final List<Favorites.Team> teams = new ArrayList<>(favTeams);
        final String teamsKeySnapshot = favTeamsKey;
        if (teams.isEmpty()) {
            silentRefreshing = false;
            myGamesLoading = false;
            myGamesError = "";
            myGamesFromCache = false;
            myGames.clear();
            if (myTeamsView) {
                render(true);
            }
            scheduleLiveRefresh();
            return;
        }
        myGamesLoading = true;
        if (!quiet) {
            myGamesError = "";
            if (myTeamsView) {
                render(true);
            }
        }
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    ExecutorService inner = Executors.newFixedThreadPool(8);
                    List<Future<List<SportsClient.Event>>> futures = new ArrayList<>();
                    Map<String, List<Favorites.Team>> byLeague = new LinkedHashMap<>();
                    for (Favorites.Team team : teams) {
                        List<Favorites.Team> list = byLeague.get(team.leaguePath);
                        if (list == null) {
                            list = new ArrayList<>();
                            byLeague.put(team.leaguePath, list);
                        }
                        list.add(team);
                    }
                    for (Map.Entry<String, List<Favorites.Team>> entry : byLeague.entrySet()) {
                        final SportsClient.League league = leagueForPath(entry.getKey());
                        if (league == null) {
                            continue;
                        }
                        final List<Favorites.Team> leagueTeams = entry.getValue();
                        if (league.path.startsWith("soccer/")) {
                            futures.add(inner.submit(() -> {
                                List<SportsClient.Event> all = SportsClient.fetchLeagueUpcoming(league);
                                Set<String> ids = new HashSet<>();
                                for (Favorites.Team team : leagueTeams) {
                                    ids.add(team.id);
                                }
                                List<SportsClient.Event> mine = new ArrayList<>();
                                for (SportsClient.Event event : all) {
                                    if (ids.contains(event.homeId) || ids.contains(event.awayId)) {
                                        mine.add(event);
                                    }
                                }
                                return mine;
                            }));
                        } else {
                            for (final Favorites.Team team : leagueTeams) {
                                futures.add(inner.submit(() -> SportsClient.fetchTeamSchedule(league, team.id)));
                            }
                        }
                    }
                    List<SportsClient.Event> combined = new ArrayList<>();
                    boolean anySuccess = false;
                    for (Future<List<SportsClient.Event>> future : futures) {
                        try {
                            combined.addAll(future.get(20, TimeUnit.SECONDS));
                            anySuccess = true;
                        } catch (Exception ignored) {
                            // One team schedule failed; keep the rest.
                        }
                    }
                    inner.shutdownNow();
                    Set<String> seen = new HashSet<>();
                    List<SportsClient.Event> upcoming = new ArrayList<>();
                    long now = System.currentTimeMillis();
                    for (SportsClient.Event event : combined) {
                        String key = event.leaguePath + ":" + event.id;
                        if (!seen.add(key) || event.isFinal()) {
                            continue;
                        }
                        if (!event.isLive() && event.startMillis < now - 3L * 60 * 60 * 1000) {
                            continue;
                        }
                        upcoming.add(event);
                    }
                    Collections.sort(upcoming, new Comparator<SportsClient.Event>() {
                        @Override
                        public int compare(SportsClient.Event a, SportsClient.Event b) {
                            int groupA = a.isLive() ? 0 : 1;
                            int groupB = b.isLive() ? 0 : 1;
                            if (groupA != groupB) {
                                return Integer.compare(groupA, groupB);
                            }
                            return Long.compare(a.startMillis, b.startMillis);
                        }
                    });
                    while (upcoming.size() > MAX_MY_GAMES) {
                        upcoming.remove(upcoming.size() - 1);
                    }
                    final boolean ok = anySuccess;
                    final List<SportsClient.Event> result = upcoming;
                    if (ok) {
                        SportsCache.saveMyGames(activity, teamsKeySnapshot, result);
                        SportsWidgetProvider.refresh(activity);
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != myGamesSeq) {
                                return;
                            }
                            myGamesLoading = false;
                            lastLoadAt = SystemClock.elapsedRealtime();
                            if (quiet) {
                                silentRefreshing = false;
                                if (!ok) {
                                    // A silent refresh keeps the scores that are on screen.
                                    scheduleLiveRefresh();
                                    return;
                                }
                                myGamesError = "";
                                myGames.clear();
                                myGames.addAll(result);
                                myGamesFromCache = false;
                                if (myTeamsView) {
                                    render(true);
                                }
                                fillListings(result, mySeq, LIST_MY);
                                scheduleLiveRefresh();
                                return;
                            }
                            if (!ok) {
                                myGames.clear();
                                myGamesError = "Couldn't load upcoming games. Check your internet connection and try again.";
                                if (showSavedMyGames(teamsKeySnapshot)) {
                                    myGamesError = "";
                                }
                            } else {
                                myGamesError = "";
                                myGames.clear();
                                myGames.addAll(result);
                                myGamesFromCache = false;
                            }
                            if (myTeamsView) {
                                render(true);
                            }
                            fillListings(result, mySeq, LIST_MY);
                            scheduleLiveRefresh();
                        }
                    });
                }
            });
        } catch (Exception e) {
            if (quiet) {
                silentRefreshing = false;
                scheduleLiveRefresh();
                return;
            }
            myGamesLoading = false;
            myGamesError = "Couldn't load upcoming games. Try again.";
            if (showSavedMyGames(teamsKeySnapshot)) {
                myGamesError = "";
            }
            if (myTeamsView) {
                render(true);
            }
            scheduleLiveRefresh();
        }
    }

    private static SportsClient.League leagueForPath(String path) {
        for (SportsClient.League league : SportsClient.LEAGUES) {
            if (league.path.equals(path)) {
                return league;
            }
        }
        return null;
    }

    /** Opens Team > My teams, used by the My Sports home-screen widget. */
    void openMyTeams() {
        chooseMyTeams();
    }

    /** Opens one favorite team's games, used by a game row on the My Sports widget. */
    void openTeamGames(String leaguePath, String leagueLabel, String teamId, String teamName) {
        SportsClient.League league = leagueForPath(leaguePath == null ? "" : leaguePath);
        if (league == null) {
            league = leagueForLabel(leagueLabel == null ? "" : leagueLabel);
        }
        if (league == null || teamId == null || teamId.isEmpty()) {
            chooseMyTeams();
            return;
        }
        String name = teamName == null ? "" : teamName.trim();
        if (name.isEmpty()) {
            for (Favorites.Team team : Favorites.loadTeams(prefs)) {
                if (team != null && teamId.equals(team.id)
                        && (league.path.equals(team.leaguePath) || league.label.equals(team.leagueLabel))) {
                    name = team.name == null ? "" : team.name.trim();
                    break;
                }
            }
        }
        myTeamsView = false;
        openMenu = MENU_NONE;
        selectedLeague = league.label;
        chooseTeam(league, teamId, name.isEmpty() ? league.label : name);
    }

    /** Shows upcoming games for the favorite teams picked in Favorites. */
    private void chooseMyTeams() {
        openMenu = MENU_NONE;
        selectedLeague = "";
        selectedTeamId = "";
        selectedTeamName = "";
        teamSeq++;
        teamLoading = false;
        teamEvents.clear();
        teamError = "";
        boolean changed = !myTeamsView;
        myTeamsView = true;
        boolean favoritesChanged = reloadFavTeams();
        if (favTeams.isEmpty()) {
            myGamesSeq++;
            myGamesLoading = false;
            myGamesError = "";
            myGamesFromCache = false;
            myGames.clear();
            render();
        } else if (changed || favoritesChanged || myGames.isEmpty()) {
            loadMyTeamsGames();
        } else {
            render(true);
        }
    }

    private void load() {
        load(false);
    }

    /**
     * Loads the ESPN scoreboard. A quiet load keeps the scores on screen and
     * runs on the live refresh timer.
     */
    private void load(final boolean quiet) {
        if (loading) {
            return;
        }
        if (quiet) {
            if (silentRefreshing) {
                scheduleLiveRefresh();
                return;
            }
            silentRefreshing = true;
        } else {
            silentRefreshing = false;
            loading = true;
            loaded = false;
            error = null;
            render();
        }
        final int mySeq = quiet ? seq : ++seq;
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<SportsClient.Event> result = null;
                    Exception failure = null;
                    try {
                        result = SportsClient.fetchAll();
                    } catch (Exception e) {
                        failure = e;
                    }
                    final List<SportsClient.Event> found = result;
                    final Exception failed = failure;
                    if (found != null) {
                        SportsCache.saveEvents(activity, found);
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                if (quiet) {
                                    silentRefreshing = false;
                                }
                                return;
                            }
                            if (quiet) {
                                silentRefreshing = false;
                                lastLoadAt = SystemClock.elapsedRealtime();
                                if (failed == null && found != null) {
                                    loaded = true;
                                    error = null;
                                    eventsFromCache = false;
                                    events.clear();
                                    events.addAll(found);
                                    render(true);
                                    fillListings(found, mySeq, LIST_MAIN);
                                }
                                scheduleLiveRefresh();
                                return;
                            }
                            loading = false;
                            if (failed != null || found == null) {
                                error = "Couldn't load sports. Check your internet connection and try again.";
                                loaded = showSavedEvents();
                            } else {
                                loaded = true;
                                eventsFromCache = false;
                                lastLoadAt = SystemClock.elapsedRealtime();
                                events.clear();
                                events.addAll(found);
                            }
                            render();
                            fillListings(found, mySeq, LIST_MAIN);
                            if (loaded && !selectedTeamId.isEmpty()) {
                                SportsClient.League league = leagueForLabel(selectedLeague);
                                if (league != null) {
                                    loadTeamSchedule(league, selectedTeamId);
                                }
                            }
                            scheduleLiveRefresh();
                        }
                    });
                }
            });
        } catch (Exception e) {
            if (quiet) {
                silentRefreshing = false;
                scheduleLiveRefresh();
                return;
            }
            loading = false;
            error = "Couldn't load sports. Try again.";
            loaded = showSavedEvents();
            render();
            scheduleLiveRefresh();
        }
    }

    private static SportsClient.League leagueForLabel(String label) {
        for (SportsClient.League league : SportsClient.LEAGUES) {
            if (league.label.equals(label)) {
                return league;
            }
        }
        return null;
    }

    private void loadTeams(final SportsClient.League league) {
        if (league == null || teamCache.containsKey(league.path) || teamsLoading.contains(league.path)) {
            return;
        }
        teamsLoading.add(league.path);
        teamErrors.remove(league.path);
        render(true);
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<SportsClient.Team> found = null;
                    try {
                        found = SportsClient.fetchTeams(league);
                    } catch (Exception ignored) {
                        // Reported below.
                    }
                    final List<SportsClient.Team> result = found;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            teamsLoading.remove(league.path);
                            if (result == null) {
                                teamErrors.put(league.path,
                                        "Couldn't load teams. Check your internet connection and try again.");
                            } else {
                                teamCache.put(league.path, result);
                            }
                            if (openMenu == MENU_TEAM) {
                                render(true);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            teamsLoading.remove(league.path);
            teamErrors.put(league.path, "Couldn't load teams. Try again.");
            render(true);
        }
    }

    private void loadTeamSchedule(final SportsClient.League league, final String teamId) {
        loadTeamSchedule(league, teamId, false);
    }

    private void loadTeamSchedule(final SportsClient.League league, final String teamId,
                                  final boolean quiet) {
        if (quiet) {
            if (silentRefreshing || teamLoading) {
                scheduleLiveRefresh();
                return;
            }
            silentRefreshing = true;
        } else {
            silentRefreshing = false;
            teamSeq++;
        }
        final int mySeq = teamSeq;
        if (!quiet) {
            teamLoading = true;
            teamError = "";
            teamGamesFromCache = false;
            teamEvents.clear();
            render();
        }
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<SportsClient.Event> found = null;
                    Exception failure = null;
                    try {
                        found = SportsClient.fetchTeamSchedule(league, teamId);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final List<SportsClient.Event> result = found;
                    final Exception failed = failure;
                    if (failed == null && result != null && league != null) {
                        SportsCache.saveTeamGames(activity, league.path, teamId, result);
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != teamSeq) {
                                return;
                            }
                            lastLoadAt = SystemClock.elapsedRealtime();
                            if (quiet) {
                                silentRefreshing = false;
                                if (failed != null || result == null) {
                                    scheduleLiveRefresh();
                                    return;
                                }
                                teamEvents.clear();
                                teamEvents.addAll(result);
                                teamGamesFromCache = false;
                                render(true);
                                fillListings(result, mySeq, LIST_TEAM);
                                scheduleLiveRefresh();
                                return;
                            }
                            teamLoading = false;
                            if (failed != null || result == null) {
                                teamError = "Couldn't load games for " + selectedTeamName
                                        + ". Check your internet connection and try again.";
                                if (showSavedTeamGames(league == null ? "" : league.path, teamId)) {
                                    teamError = "";
                                }
                            } else {
                                teamGamesFromCache = false;
                                teamEvents.clear();
                                teamEvents.addAll(result);
                            }
                            render();
                            if (failed == null && result != null) {
                                fillListings(result, mySeq, LIST_TEAM);
                            }
                            scheduleLiveRefresh();
                        }
                    });
                }
            });
        } catch (Exception e) {
            if (quiet) {
                silentRefreshing = false;
                scheduleLiveRefresh();
                return;
            }
            teamLoading = false;
            teamError = "Couldn't load games for " + selectedTeamName + ". Try again.";
            if (showSavedTeamGames(league == null ? "" : league.path, teamId)) {
                teamError = "";
            }
            render();
            scheduleLiveRefresh();
        }
    }

    /**
     * Looks up US TV listings for soccer games that have no network, then fills the
     * cards on the UI thread. Runs after the scores show, so slow listings never hold up
     * the Sports tab.
     */
    private void fillListings(final List<SportsClient.Event> list, final int expectedSeq,
                              final int target) {
        if (list == null || list.isEmpty()) {
            return;
        }
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    final List<TvListingsClient.Listing> found = TvListingsClient.lookup(list);
                    if (found.isEmpty()) {
                        return;
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (target == LIST_MAIN) {
                                if (expectedSeq != seq || !loaded || myTeamsView) {
                                    return;
                                }
                            } else if (target == LIST_MY) {
                                if (expectedSeq != myGamesSeq) {
                                    return;
                                }
                            } else if (expectedSeq != teamSeq) {
                                return;
                            }
                            TvListingsClient.apply(found);
                            if (target == LIST_MY) {
                                if (myTeamsView) {
                                    render(true);
                                }
                            } else {
                                render(true);
                            }
                        }
                    });
                }
            });
        } catch (Exception ignored) {
            // TV listings are optional; ESPN data stays on the cards.
        }
    }

    // ---------------------------------------------------------------------
    // Menu actions
    // ---------------------------------------------------------------------

    private void toggleMenu(int menu) {
        openMenu = openMenu == menu ? MENU_NONE : menu;
        if (openMenu == MENU_TEAM && !selectedLeague.isEmpty()) {
            SportsClient.League league = leagueForLabel(selectedLeague);
            if (league != null) {
                loadTeams(league);
            }
        }
        render(true);
    }

    private void chooseLeague(String label) {
        myTeamsView = false;
        selectedLeague = label;
        selectedTeamId = "";
        selectedTeamName = "";
        openMenu = MENU_NONE;
        teamSeq++;
        teamLoading = false;
        teamEvents.clear();
        teamError = "";
        render();
    }

    private void chooseTeam(SportsClient.League league, String teamId, String teamName) {
        myTeamsView = false;
        selectedTeamId = teamId == null ? "" : teamId;
        selectedTeamName = teamName == null ? "" : teamName;
        openMenu = MENU_NONE;
        teamEvents.clear();
        teamError = "";
        if (selectedTeamId.isEmpty() || league == null) {
            teamSeq++;
            teamLoading = false;
            render();
            return;
        }
        loadTeamSchedule(league, selectedTeamId);
    }

    // ---------------------------------------------------------------------
    // My services filter
    // ---------------------------------------------------------------------

    /** True when games are narrowed to the services the user marked. */
    private boolean filterActive() {
        return myServicesOnly && !WatchAlerts.myServices(prefs).isEmpty();
    }

    /** Games with at least one watch service the user marked. */
    private List<SportsClient.Event> visibleEvents(List<SportsClient.Event> list) {
        if (!filterActive()) {
            return list;
        }
        Set<String> mine = WatchAlerts.myServices(prefs);
        List<SportsClient.Event> shown = new ArrayList<>();
        for (SportsClient.Event event : list) {
            for (ServiceCatalog.Service service : event.watchServices) {
                if (mine.contains(ServiceCatalog.keyFor(null, service.name))) {
                    shown.add(event);
                    break;
                }
            }
        }
        return shown;
    }

    private void setMyServicesOnly(boolean value) {
        myServicesOnly = value;
        prefs.edit().putBoolean(PREF_MY_SERVICES, value).apply();
        render();
    }

    private void addFilterEmptyCard(String titleText, String bodyText) {
        LinearLayout card = cardBox();
        card.addView(tv(titleText, 16, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(bodyText, 13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        TextView clear = Ui.button(activity, "Show all games", 12, Ui.BTN_SECONDARY);
        clear.setOnClickListener(v -> setMyServicesOnly(false));
        add(card, clear, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        add(content, card, MATCH, WRAP, 0, 12, 0, 0);
    }

    // ---------------------------------------------------------------------
    // Saved scores when offline
    // ---------------------------------------------------------------------

    private static final String SAVED_SCORES_NOTE =
            "Offline \u00B7 Saved scores from your last check. Tap Refresh to try again.";

    /** Shows the saved main scoreboard when the network fails. True when scores can show. */
    private boolean showSavedEvents() {
        if (!events.isEmpty()) {
            eventsFromCache = true;
            return true;
        }
        SportsCache.Saved saved = SportsCache.loadEvents(activity);
        if (saved.isEmpty()) {
            eventsFromCache = false;
            return false;
        }
        events.clear();
        events.addAll(saved.events);
        eventsFromCache = true;
        return true;
    }

    /** Shows the saved games for My teams when the network fails. */
    private boolean showSavedMyGames(String teamsKey) {
        if (!myGames.isEmpty()) {
            myGamesFromCache = true;
            return true;
        }
        SportsCache.Saved saved = SportsCache.loadMyGames(activity, teamsKey);
        if (saved.isEmpty()) {
            myGamesFromCache = false;
            return false;
        }
        myGames.clear();
        myGames.addAll(saved.events);
        myGamesFromCache = true;
        return true;
    }

    /** Shows the saved games for the open team when the network fails. */
    private boolean showSavedTeamGames(String leaguePath, String teamId) {
        if (!teamEvents.isEmpty()) {
            teamGamesFromCache = true;
            return true;
        }
        SportsCache.Saved saved = SportsCache.loadTeamGames(activity, leaguePath, teamId);
        if (saved.isEmpty()) {
            teamGamesFromCache = false;
            return false;
        }
        teamEvents.clear();
        teamEvents.addAll(saved.events);
        teamGamesFromCache = true;
        return true;
    }

    /** Small note that says the scores on screen are saved data. */
    private LinearLayout savedBanner(String message) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rounded(Ui.R_CARD, Ui.withAlpha(Ui.ACCENT, 0.14f), 0, 0));
        box.setPadding(dp(13), dp(11), dp(13), dp(11));
        TextView text = tv(message, 12.5f, Ui.MUTED, false);
        text.setLineSpacing(0, 1.15f);
        box.addView(text, new LinearLayout.LayoutParams(MATCH, WRAP));
        return box;
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        render(false);
    }

    private void render(boolean keepScroll) {
        final int oldScrollY = scroll.getScrollY();
        reminderSignature = currentReminderSignature();
        teamAlertsCheckedView = null;
        content.removeAllViews();

        TextView intro = tv(myTeamsView
                        ? "Upcoming games for your favorite teams. Tap Open to watch in the service app. Use the Team menu to pick another team. Change your teams in Favorites."
                        : "Live games and upcoming matchups from ESPN. Use League or Team to narrow the list. Pick My teams in the Team menu for your favorite teams.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        content.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout.LayoutParams menuParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        menuParams.topMargin = dp(12);
        content.addView(buildMenu(), menuParams);

        if (filterActive()) {
            TextView filterNote = tv("Showing games on your services: "
                            + WatchAlerts.myServicesText(prefs) + ".", 12, Ui.MUTED, false);
            filterNote.setLineSpacing(0, 1.15f);
            add(content, filterNote, MATCH, WRAP, 0, 8, 0, 0);
        }

        if (hasLiveGames() && !loading && !teamLoading
                && !(myTeamsView && myGamesLoading && myGames.isEmpty())) {
            add(content, tv("Live scores refresh every 30 seconds.", 11.5f, Ui.DIM, false),
                    MATCH, WRAP, 0, 6, 0, 0);
        }

        if (myTeamsView) {
            addMyTeamsSection();
            addFooter();
            final boolean keepMy = keepScroll;
            scroll.post(() -> scroll.scrollTo(0, keepMy ? oldScrollY : 0));
            return;
        }

        if (loading) {
            content.addView(buildLoading(), new LinearLayout.LayoutParams(MATCH, WRAP));
            scroll.post(() -> scroll.scrollTo(0, 0));
            return;
        }

        if (error != null && events.isEmpty()) {
            content.addView(buildError(), new LinearLayout.LayoutParams(MATCH, WRAP));
            scroll.post(() -> scroll.scrollTo(0, 0));
            return;
        }

        if (selectedTeamId.isEmpty() && eventsFromCache && !events.isEmpty()) {
            add(content, savedBanner(SAVED_SCORES_NOTE), MATCH, WRAP, 0, 10, 0, 0);
        }

        if (!selectedTeamId.isEmpty()) {
            addTeamSection();
            addFooter();
            final boolean keep = keepScroll;
            scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
            return;
        }

        Map<String, List<SportsClient.Event>> groups = new LinkedHashMap<>();
        for (SportsClient.Event event : visibleEvents(events)) {
            List<SportsClient.Event> list = groups.get(event.leagueLabel);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(event.leagueLabel, list);
            }
            list.add(event);
        }

        if (!selectedLeague.isEmpty()) {
            List<SportsClient.Event> leagueEvents = groups.get(selectedLeague);
            addHeading((selectedLeague).toUpperCase(Locale.US), 20);
            if (leagueEvents == null || leagueEvents.isEmpty()) {
                if (filterActive()) {
                    addFilterEmptyCard("No games on your services right now",
                            "No " + selectedLeague + " games are on your marked services. Choose another league, or tap Show all games.");
                } else {
                    addEmptyCard("No games on the scoreboard right now",
                            "ESPN has no games for " + selectedLeague
                                    + " in the next week. Try Refresh later, or choose an earlier date when the season starts.",
                            true);
                }
            } else {
                for (SportsClient.Event event : leagueEvents) {
                    add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
                }
            }
        } else if (groups.isEmpty()) {
            if (filterActive() && !events.isEmpty()) {
                addFilterEmptyCard("No games on your services right now",
                        "None of the games on the scoreboard are on your marked services. Try Refresh later, or tap Show all games.");
            } else {
                addEmptyCard("No games on the scoreboard right now",
                        "Try Refresh later, or choose an earlier date when the season starts.",
                        false);
            }
        } else {
            for (Map.Entry<String, List<SportsClient.Event>> entry : groups.entrySet()) {
                addHeading(entry.getKey().toUpperCase(Locale.US), 20);
                for (SportsClient.Event event : entry.getValue()) {
                    add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
                }
            }
        }

        addFooter();
        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    private void addMyTeamsSection() {
        addHeading("MY TEAMS", 16);
        if (!favTeams.isEmpty()) {
            add(content, buildTeamAlertsCard(), MATCH, WRAP, 0, 10, 0, 0);
        }
        if (myGamesFromCache && !myGames.isEmpty()) {
            add(content, savedBanner(SAVED_SCORES_NOTE), MATCH, WRAP, 0, 10, 0, 0);
        }
        if (favTeams.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite teams yet", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Pick the teams you follow in Favorites. Their next games then show here.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(content, card, MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        if (myGamesLoading && myGames.isEmpty()) {
            content.addView(buildLoading(), new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        if (!myGamesError.isEmpty() && myGames.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("Couldn't load upcoming games", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(myGamesError, 13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            TextView retry = Ui.button(activity, "Try again", 12, Ui.BTN_SECONDARY);
            retry.setOnClickListener(v -> loadMyTeamsGames());
            add(card, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
            add(content, card, MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        if (myGames.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No upcoming games found", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("ESPN has no scheduled games for your teams right now. Check again later.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(content, card, MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        List<SportsClient.Event> shownMy = visibleEvents(myGames);
        if (shownMy.isEmpty() && filterActive()) {
            addFilterEmptyCard("No games on your services right now",
                    "None of the upcoming games for your teams are on your marked services. Tap Show all games to see them.");
            return;
        }
        for (SportsClient.Event event : shownMy) {
            add(content, buildMyGameCard(event), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private LinearLayout buildMyGameCard(final SportsClient.Event event) {
        return buildGameCard(event, true);
    }

    /** Card that turns team game alerts on or off for the favorite teams. */
    private View buildTeamAlertsCard() {
        LinearLayout card = cardBox();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        boolean on = TeamAlerts.isOn(activity);
        card.addView(tv("Team game alerts", 14.5f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        String body;
        if (on) {
            body = "On. You get a phone alert when a favorite team has a game in the next 24 hours. "
                    + "The app checks every 12 hours and when you open Sports.";
        } else {
            body = "Get a phone alert when a favorite team has a game in the next 24 hours, "
                    + "for example \"Today, 7:30 PM\".";
        }
        TextView bodyView = tv(body, 12.5f, Ui.MUTED, false);
        bodyView.setLineSpacing(0, 1.15f);
        add(card, bodyView, MATCH, WRAP, 0, 5, 0, 0);
        if (on) {
            TextView checked = tv(TeamAlerts.lastCheckedText(TeamAlerts.lastChecked(activity)),
                    12f, Ui.DIM, false);
            teamAlertsCheckedView = checked;
            add(card, checked, MATCH, WRAP, 0, 5, 0, 0);
        }
        TextView toggle = Ui.button(activity, on ? "Game alerts: On" : "Game alerts: Off", 12,
                on ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        toggle.setContentDescription(on
                ? "Team game alerts on. Tap to turn off team game alerts."
                : "Team game alerts off. Tap to turn on team game alerts.");
        toggle.setOnClickListener(v -> toggleTeamAlerts());
        add(card, toggle, WRAP, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
        return card;
    }

    /** Turns team game alerts on or off, and asks for the notification permission when needed. */
    private void toggleTeamAlerts() {
        if (TeamAlerts.isOn(activity)) {
            TeamAlerts.setOn(activity, false);
            render(true);
            Toast.makeText(activity, "Team game alerts off.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(activity,
                    "Allow notifications so game alerts can show. Tap Game alerts again after you allow them.",
                    Toast.LENGTH_LONG).show();
            ensureNotificationPermission();
            return;
        }
        TeamAlerts.setOn(activity, true);
        render(true);
        Toast.makeText(activity, "Team game alerts on.", Toast.LENGTH_SHORT).show();
        checkTeamAlertsNow();
    }

    /** Checks the favorite team schedules in the background and updates the Last checked line. */
    private void checkTeamAlertsNow() {
        if (!TeamAlerts.isOn(activity) || favTeams.isEmpty()) {
            return;
        }
        try {
            pool.execute(() -> {
                try {
                    TeamAlerts.checkNow(activity);
                } catch (Exception ignored) {
                    // The next 12-hour check tries again.
                }
                main.post(() -> {
                    TextView view = teamAlertsCheckedView;
                    if (view != null && TeamAlerts.isOn(activity)) {
                        view.setText(TeamAlerts.lastCheckedText(TeamAlerts.lastChecked(activity)));
                    }
                });
            });
        } catch (Exception ignored) {
            // The next 12-hour check tries again.
        }
    }

    /** Horizontal card that matches the Plex video cards. */
    private LinearLayout rowCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        return card;
    }

    /** One muted line: state, league (when asked), game detail, and TV channels. */
    private String buildEventMeta(final SportsClient.Event event, boolean withLeague) {
        StringBuilder meta = new StringBuilder();
        String state = stateText(event);
        if ("LIVE".equals(state)) {
            state = "Live";
        } else if ("FINAL".equals(state)) {
            state = "Final";
        }
        meta.append(state);
        if (withLeague && !event.leagueLabel.isEmpty()) {
            meta.append(" \u00B7 ").append(event.leagueLabel);
        }
        if (event.isLive() || event.isFinal()) {
            if (!event.shortDetail.isEmpty()
                    && !event.shortDetail.equalsIgnoreCase(event.statusLabel)
                    && !"final".equalsIgnoreCase(event.shortDetail)) {
                meta.append(" \u00B7 ").append(event.shortDetail);
            }
        }
        if (!event.broadcasts.isEmpty()) {
            meta.append(" \u00B7 ").append(TextUtils.join(" \u00B7 ", event.broadcasts));
        }
        return meta.toString();
    }

    /** Open buttons at the right of a card, in the place of the Play button on Plex cards. */
    private void addWatchButtons(LinearLayout card, final SportsClient.Event event) {
        int watchCount = Math.min(2, event.watchServices.size());
        if (watchCount == 0) {
            return;
        }
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < watchCount; i++) {
            final ServiceCatalog.Service service = event.watchServices.get(i);
            TextView button = Ui.button(activity, "Open " + service.name, 11.5f,
                    i == 0 ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            button.setPadding(dp(10), 0, dp(10), 0);
            button.setOnClickListener(v -> openService(service));
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                    watchButtonWidth(service.name), dp(34));
            if (i > 0) {
                buttonParams.topMargin = dp(6);
            }
            actions.addView(button, buttonParams);
        }
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        actionParams.leftMargin = dp(10);
        card.addView(actions, actionParams);
    }

    /** Width of the Open button column, so team names do not run under it. */
    private int watchColumnWidth(final SportsClient.Event event) {
        int watchCount = Math.min(2, event.watchServices.size());
        if (watchCount == 0) {
            return 0;
        }
        int widest = 0;
        for (int i = 0; i < watchCount; i++) {
            widest = Math.max(widest, watchButtonWidth(event.watchServices.get(i).name));
        }
        return widest + dp(10);
    }

    /** Width of one Open button. It is capped so team names keep room at large text. */
    private int watchButtonWidth(String serviceName) {
        TextView probe = Ui.button(activity, "Open " + serviceName, 11.5f, Ui.BTN_PRIMARY);
        probe.setPadding(dp(10), 0, dp(10), 0);
        probe.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int cap = Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.34f);
        return Math.min(probe.getMeasuredWidth(), cap);
    }

    private void addTeamSection() {
        addHeading((selectedLeague + "  \u00B7  " + selectedTeamName).toUpperCase(Locale.US), 20);
        if (teamLoading) {
            content.addView(buildLoading(), new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        if (teamGamesFromCache && !teamEvents.isEmpty()) {
            add(content, savedBanner(SAVED_SCORES_NOTE), MATCH, WRAP, 0, 10, 0, 0);
        }
        if (!teamError.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("Couldn't load games", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(teamError, 13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            TextView retry = Ui.button(activity, "Try again", 12, Ui.BTN_PRIMARY);
            retry.setOnClickListener(v -> {
                SportsClient.League league = leagueForLabel(selectedLeague);
                if (league != null) {
                    loadTeamSchedule(league, selectedTeamId);
                }
            });
            add(card, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
            add(content, card, MATCH, WRAP, 0, 14, 0, 0);
            return;
        }
        if (teamEvents.isEmpty()) {
            addEmptyCard("No upcoming games found",
                    "ESPN has no scheduled games for " + selectedTeamName
                            + " in the next two months. Choose another team or check again later.",
                    true);
            return;
        }
        List<SportsClient.Event> shownTeam = visibleEvents(teamEvents);
        if (shownTeam.isEmpty() && filterActive()) {
            addFilterEmptyCard("No games on your services right now",
                    "None of the upcoming games for " + selectedTeamName
                            + " are on your marked services. Tap Show all games to see them.");
            return;
        }
        for (SportsClient.Event event : shownTeam) {
            add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private void addHeading(String text, int topDp) {
        add(content, Ui.eyebrow(activity, text), MATCH, WRAP, 0, topDp, 0, 0);
    }

    private void addEmptyCard(String titleText, String bodyText, boolean showClear) {
        LinearLayout card = cardBox();
        card.addView(tv(titleText, 16, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(bodyText, 13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        if (showClear) {
            TextView clear = Ui.button(activity, "Show all games", 12, Ui.BTN_SECONDARY);
            clear.setOnClickListener(v -> chooseLeague(""));
            add(card, clear, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        }
        add(content, card, MATCH, WRAP, 0, 12, 0, 0);
    }

    // ---------------------------------------------------------------------
    // Top-level League and Team menus
    // ---------------------------------------------------------------------

    private View buildMenu() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        String leagueValue = selectedLeague.isEmpty() ? "All leagues" : selectedLeague;
        TextView leagueButton = SportsMenu.button(activity, "League", leagueValue, openMenu == MENU_LEAGUE);
        leagueButton.setContentDescription("League menu. Current choice: " + leagueValue);
        leagueButton.setOnClickListener(v -> toggleMenu(MENU_LEAGUE));
        buttons.addView(leagueButton, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));

        String teamValue = myTeamsView ? "My teams"
                : (selectedTeamId.isEmpty() ? "All teams" : selectedTeamName);
        TextView teamButton = SportsMenu.button(activity, "Team", teamValue, openMenu == MENU_TEAM);
        teamButton.setContentDescription("Team menu. Current choice: " + teamValue);
        teamButton.setOnClickListener(v -> toggleMenu(MENU_TEAM));
        LinearLayout.LayoutParams teamParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        teamParams.leftMargin = dp(8);
        buttons.addView(teamButton, teamParams);
        box.addView(buttons, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (!WatchAlerts.myServices(prefs).isEmpty()) {
            LinearLayout chipRow = new LinearLayout(activity);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            TextView chip = Ui.button(activity, "My services", 11.5f,
                    myServicesOnly ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            chip.setContentDescription("Show only games on my services"
                    + (myServicesOnly ? ", selected" : ""));
            chip.setOnClickListener(v -> setMyServicesOnly(!myServicesOnly));
            chipRow.addView(chip, new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT)));
            add(box, chipRow, MATCH, WRAP, 0, 8, 0, 0);
        }

        if (openMenu == MENU_LEAGUE) {
            box.addView(buildLeaguePanel(), panelParams());
        } else if (openMenu == MENU_TEAM) {
            box.addView(buildTeamPanel(), panelParams());
        }
        return box;
    }

    private LinearLayout.LayoutParams panelParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(8);
        return params;
    }

    private View buildLeaguePanel() {
        LinearLayout panel = SportsMenu.panel(activity);
        panel.addView(SportsMenu.sectionLabel(activity, "CHOOSE A LEAGUE"),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        SportsMenu.addLeagueChoices(activity, panel, selectedLeague, true, this::chooseLeague);
        return panel;
    }

    private View buildTeamPanel() {
        LinearLayout panel = SportsMenu.panel(activity);
        panel.addView(SportsMenu.sectionLabel(activity, "MY TEAMS"),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        final int teamCount = Favorites.loadTeams(prefs).size();
        TextView myTeams = Ui.button(activity, "My teams (" + teamCount + ")", 12,
                myTeamsView ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        myTeams.setContentDescription("My teams, " + teamCount
                + (myTeamsView ? ", selected" : ""));
        myTeams.setOnClickListener(v -> chooseMyTeams());
        LinearLayout.LayoutParams myTeamsParams = new LinearLayout.LayoutParams(MATCH, dp(Ui.BTN_HEIGHT));
        myTeamsParams.topMargin = dp(8);
        panel.addView(myTeams, myTeamsParams);
        add(panel, tv("Upcoming games for the teams you follow in Favorites.", 12, Ui.MUTED, false),
                MATCH, WRAP, 0, 5, 0, 0);

        if (selectedLeague.isEmpty()) {
            add(panel, SportsMenu.sectionLabel(activity, "CHOOSE A LEAGUE FIRST"),
                    MATCH, WRAP, 0, 14, 0, 0);
            TextView note = tv("Pick a league. Then pick a team from that league.",
                    12.5f, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(panel, note, MATCH, WRAP, 0, 4, 0, 0);
            SportsMenu.addLeagueChoices(activity, panel, "", false, label -> {
                selectedLeague = label;
                selectedTeamId = "";
                selectedTeamName = "";
                SportsClient.League found = leagueForLabel(label);
                if (found != null) {
                    loadTeams(found);
                }
                render(true);
            });
            return panel;
        }

        final SportsClient.League league = leagueForLabel(selectedLeague);
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = SportsMenu.sectionLabel(activity, "TEAMS  \u00B7  " + selectedLeague);
        top.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView change = Ui.button(activity, "Change league", 10.5f, Ui.BTN_SECONDARY);
        change.setOnClickListener(v -> {
            selectedLeague = "";
            selectedTeamId = "";
            selectedTeamName = "";
            teamSeq++;
            teamLoading = false;
            teamEvents.clear();
            render(true);
        });
        top.addView(change, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_SMALL)));
        add(panel, top, MATCH, WRAP, 0, 14, 0, 0);

        if (league == null) {
            return panel;
        }
        if (teamsLoading.contains(league.path)) {
            add(panel, tv("Loading teams\u2026", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 10, 0, 0);
            return panel;
        }
        String loadError = teamErrors.get(league.path);
        if (loadError != null) {
            TextView errorView = tv(loadError, 12.5f, Ui.RED, false);
            errorView.setLineSpacing(0, 1.15f);
            add(panel, errorView, MATCH, WRAP, 0, 10, 0, 0);
            TextView retry = Ui.button(activity, "Try again", 12, Ui.BTN_PRIMARY);
            retry.setOnClickListener(v -> loadTeams(league));
            add(panel, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);
            return panel;
        }
        List<SportsClient.Team> teams = teamCache.get(league.path);
        if (teams == null) {
            loadTeams(league);
            add(panel, tv("Loading teams\u2026", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 10, 0, 0);
            return panel;
        }

        TextView allTeams = Ui.button(activity, "All teams", 12,
                selectedTeamId.isEmpty() ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        allTeams.setContentDescription("All teams" + (selectedTeamId.isEmpty() ? ", selected" : ""));
        allTeams.setOnClickListener(v -> chooseTeam(league, "", ""));
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(MATCH, dp(Ui.BTN_HEIGHT));
        allParams.topMargin = dp(8);
        panel.addView(allTeams, allParams);

        if (teams.isEmpty()) {
            add(panel, tv("ESPN has no team list for this league right now.", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 10, 0, 0);
            return panel;
        }
        for (final SportsClient.Team team : teams) {
            boolean selected = selectedTeamId.equals(team.id);
            TextView button = Ui.button(activity, team.name, 11.5f,
                    selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            button.setContentDescription(team.name + (selected ? ", selected" : ""));
            button.setOnClickListener(v -> chooseTeam(league, team.id, team.name));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(Ui.BTN_HEIGHT));
            params.topMargin = dp(6);
            panel.addView(button, params);
        }
        return panel;
    }

    // ---------------------------------------------------------------------
    // Cards and dialogs
    // ---------------------------------------------------------------------

    private LinearLayout buildLoading() {
        LinearLayout card = cardBox();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar progress = new ProgressBar(activity);
        progress.setIndeterminate(true);
        if (progress.getIndeterminateDrawable() != null) {
            progress.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, PorterDuff.Mode.SRC_IN);
        }
        card.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView text = tv("Loading live scores and schedules\u2026", 13.5f, Ui.MUTED, false);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        textParams.leftMargin = dp(12);
        card.addView(text, textParams);
        return card;
    }

    private LinearLayout buildError() {
        LinearLayout card = cardBox();
        card.addView(tv("Couldn't load sports", 16, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(error == null ? "Check your internet connection and try again." : error,
                13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        TextView retry = Ui.button(activity, "Try again", 12, Ui.BTN_PRIMARY);
        retry.setOnClickListener(v -> load());
        add(card, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        return card;
    }

    private LinearLayout buildEventCard(final SportsClient.Event event) {
        return buildGameCard(event, false);
    }

    /** One compact game card: two team rows with logos, scores or records, and one meta line. */
    private LinearLayout buildGameCard(final SportsClient.Event event, boolean withLeague) {
        LinearLayout card = rowCard();

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        card.addView(column, columnParams);

        int nameWidth = sharedTeamNameWidth(event);
        column.addView(buildTeamRow(event, true, nameWidth), new LinearLayout.LayoutParams(MATCH, WRAP));
        column.addView(buildTeamRow(event, false, nameWidth), teamRowParams(4));

        TextView metaView = tv(buildEventMeta(event, withLeague), 11.5f,
                event.isLive() ? Ui.RED : Ui.MUTED, event.isLive());
        metaView.setMaxLines(2);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        add(column, metaView, MATCH, WRAP, 0, 7, 0, 0);

        if (withLeague && event.watchServices.isEmpty()) {
            add(column, tv("No watch app listed", 11.5f, Ui.DIM, false),
                    MATCH, WRAP, 0, 2, 0, 0);
        }
        if (isUpcoming(event)) {
            addGameActions(column, event);
        }
        if (largeTextLayout()) {
            // At large text the watch buttons go under the game, so team names keep the width.
            addWatchButtonsRow(column, event);
        } else {
            addWatchButtons(card, event);
        }
        return card;
    }

    /** True when the phone text size is set large. Cards stack the watch buttons then. */
    private boolean largeTextLayout() {
        return activity.getResources().getConfiguration().fontScale >= 1.4f;
    }

    /** Watch buttons in one row under the game card, for large text. */
    private void addWatchButtonsRow(LinearLayout column, final SportsClient.Event event) {
        int watchCount = Math.min(2, event.watchServices.size());
        if (watchCount == 0) {
            return;
        }
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < watchCount; i++) {
            final ServiceCatalog.Service service = event.watchServices.get(i);
            TextView button = Ui.button(activity, "Open " + service.name, 11.5f,
                    i == 0 ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            button.setPadding(dp(10), 0, dp(10), 0);
            button.setOnClickListener(v -> openService(service));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
            if (i > 0) {
                params.leftMargin = dp(6);
            }
            row.addView(button, params);
        }
        add(column, row, MATCH, WRAP, 0, 8, 0, 0);
    }

    /** True for a game that has not started and is not final yet. */
    private static boolean isUpcoming(SportsClient.Event event) {
        return !event.isLive() && !event.isFinal()
                && event.startMillis > System.currentTimeMillis();
    }

    /** Reminder and calendar buttons under an upcoming game. */
    private void addGameActions(LinearLayout column, final SportsClient.Event event) {
        final String key = GameReminders.keyFor(event);
        GameReminders.Reminder saved = GameReminders.find(activity, key);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView remind = Ui.button(activity, saved != null ? "Reminder on" : "Remind me", 10.5f,
                saved != null ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        remind.setPadding(dp(4), 0, dp(4), 0);
        remind.setContentDescription(saved != null
                ? "Reminder on, " + GameReminders.leadText(saved.leadMinutes)
                        + " before the game. Tap to change or remove."
                : "Remind me before this game");
        remind.setOnClickListener(v -> showReminderDialog(event));
        row.addView(remind, new LinearLayout.LayoutParams(0, dp(Ui.BTN_SMALL), 1f));

        TextView calendar = Ui.button(activity, "Calendar", 10.5f, Ui.BTN_SECONDARY);
        calendar.setPadding(dp(4), 0, dp(4), 0);
        calendar.setContentDescription("Add this game to your calendar");
        calendar.setOnClickListener(v -> addToCalendar(event));
        LinearLayout.LayoutParams calendarParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_SMALL), 1f);
        calendarParams.leftMargin = dp(6);
        row.addView(calendar, calendarParams);

        add(column, row, MATCH, WRAP, 0, 8, 0, 0);
    }

    private void showReminderDialog(final SportsClient.Event event) {
        final String key = GameReminders.keyFor(event);
        final GameReminders.Reminder existing = GameReminders.find(activity, key);
        ensureNotificationPermission();
        long now = System.currentTimeMillis();
        final int[] leadChoices = {5, 15, 30, 60};
        final List<String> labels = new ArrayList<>();
        final List<Integer> values = new ArrayList<>();
        for (int lead : leadChoices) {
            if (event.startMillis - lead * 60_000L > now + 15_000L) {
                labels.add("Reminder " + GameReminders.leadText(lead) + " before");
                values.add(lead);
            }
        }
        if (existing != null) {
            labels.add("Remove reminder");
            values.add(-1);
        }
        if (labels.isEmpty()) {
            Toast.makeText(activity, "This game starts too soon for a reminder.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(GameReminders.matchupFor(event))
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    int value = values.get(which);
                    if (value < 0) {
                        removeReminder(event);
                    } else {
                        saveReminder(event, value);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFY);
        } catch (Exception ignored) {
            // The save step checks the permission again.
        }
    }

    private void saveReminder(final SportsClient.Event event, int leadMinutes) {
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(activity,
                    "Allow notifications so the reminder can show. Tap Remind me again after you allow them.",
                    Toast.LENGTH_LONG).show();
            ensureNotificationPermission();
            return;
        }
        GameReminders.put(activity, GameReminders.fromEvent(event, leadMinutes));
        render(true);
        Toast.makeText(activity,
                "Reminder set: " + GameReminders.leadText(leadMinutes) + " before the game.",
                Toast.LENGTH_SHORT).show();
        maybeAskExactAlarm();
    }

    /**
     * Android 12 and newer can delay an inexact alarm by up to an hour. Ask once
     * to open the Alarms & reminders setting so the reminder arrives on time.
     */
    private void maybeAskExactAlarm() {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }
        AlarmManager alarms;
        try {
            alarms = (AlarmManager) activity.getSystemService(Activity.ALARM_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (alarms == null || alarms.canScheduleExactAlarms()) {
            return;
        }
        if (prefs.getBoolean(GameReminders.PREF_EXACT_ASKED, false)) {
            return;
        }
        prefs.edit().putBoolean(GameReminders.PREF_EXACT_ASKED, true).apply();
        new AlertDialog.Builder(activity)
                .setTitle("Get reminders on time")
                .setMessage("Android can send a game reminder late, even after the game starts, "
                        + "unless Field of Streams can set exact alarms. On the next screen, "
                        + "allow Alarms & reminders.\n\nWithout it, Android may delay the reminder "
                        + "by up to an hour.")
                .setPositiveButton("Open settings", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(activity, "Could not open settings.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    private void removeReminder(final SportsClient.Event event) {
        GameReminders.remove(activity, GameReminders.keyFor(event));
        render(true);
        Toast.makeText(activity, "Reminder removed.", Toast.LENGTH_SHORT).show();
    }

    /** Opens the phone's calendar app with the game filled in, or Google Calendar on the web. */
    private void addToCalendar(final SportsClient.Event event) {
        String title = GameReminders.matchupFor(event);
        String description = calendarDescription(event);
        long begin = event.startMillis;
        long end = begin + 3L * 60 * 60 * 1000;
        Intent insert = new Intent(Intent.ACTION_INSERT);
        insert.setData(CalendarContract.Events.CONTENT_URI);
        insert.putExtra(CalendarContract.Events.TITLE, title);
        insert.putExtra(CalendarContract.Events.DESCRIPTION, description);
        insert.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin);
        insert.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
        insert.putExtra(CalendarContract.Events.ALL_DAY, false);
        insert.putExtra(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().getId());
        try {
            activity.startActivity(insert);
        } catch (Exception e) {
            openGoogleCalendarTemplate(title, description, begin, end);
        }
    }

    /** Calendar note: matchup, time, TV, and a link that opens the service app or site. */
    private String calendarDescription(final SportsClient.Event event) {
        StringBuilder text = new StringBuilder();
        text.append(GameReminders.matchupFor(event));
        if (!event.leagueLabel.isEmpty()) {
            text.append('\n').append(event.leagueLabel);
        }
        text.append('\n').append("Starts ")
                .append(relativeDay(event.startMillis)).append(", ").append(timeOfDay(event.startMillis));
        if (!event.broadcasts.isEmpty()) {
            text.append(" \u00B7 ").append(TextUtils.join(" \u00B7 ", event.broadcasts));
        }
        ServiceCatalog.Service service = GameReminders.firstWatchService(event);
        text.append('\n').append('\n');
        if (service != null) {
            text.append("Watch on ").append(service.name).append(": ").append(service.webUrl);
            text.append('\n').append("Tap the link on your phone to open it in the ")
                    .append(service.name).append(" app when the app is installed, or in your browser.");
        } else {
            text.append("No watch app is listed for this game. Look it up in Field of Streams under Sports.");
        }
        text.append('\n').append('\n').append("Added from Field of Streams.");
        return text.toString();
    }

    private void openGoogleCalendarTemplate(String title, String description, long begin, long end) {
        DateTimeFormatter utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
        String url = "https://calendar.google.com/calendar/render?action=TEMPLATE"
                + "&text=" + Uri.encode(title)
                + "&dates=" + utc.format(Instant.ofEpochMilli(begin))
                + "/" + utc.format(Instant.ofEpochMilli(end))
                + "&details=" + Uri.encode(description);
        try {
            Toast.makeText(activity,
                    "No calendar app found. Opening Google Calendar in the browser.",
                    Toast.LENGTH_LONG).show();
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            view.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(view);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open a calendar app.", Toast.LENGTH_SHORT).show();
        }
    }

    /** Width of the longer team name, so both scores line up right next to the names. */
    private int sharedTeamNameWidth(SportsClient.Event event) {
        TextView probe = tv("", 14.5f, Ui.TEXT, true);
        float widest = Math.max(probe.getPaint().measureText(safe(event.homeName)),
                probe.getPaint().measureText(safe(event.awayName)));
        int valueWidth = (event.isLive() || event.isFinal())
                ? dp(38) : recordWidth(event.homeRecord, event.awayRecord);
        int available = activity.getResources().getDisplayMetrics().widthPixels
                - dp(40 + 20 + 80) - (largeTextLayout() ? 0 : watchColumnWidth(event)) - valueWidth;
        return Math.max(dp(56), Math.min((int) Math.ceil(widest) + dp(2), available));
    }

    /** Width that holds the longer team record on one line, for example 19-17-1. */
    private int recordWidth(String homeRecord, String awayRecord) {
        TextView probe = tv("", 11.5f, Ui.MUTED, false);
        float width = Math.max(probe.getPaint().measureText(safe(homeRecord)),
                probe.getPaint().measureText(safe(awayRecord)));
        return (int) Math.ceil(width) + dp(1);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private LinearLayout.LayoutParams teamRowParams(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(topDp);
        return params;
    }

    private LinearLayout buildTeamRow(final SportsClient.Event event, boolean home, int nameWidth) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout logoBox = new FrameLayout(activity);
        logoBox.setBackground(Ui.rounded(Ui.R_CONTROL, Ui.SURFACE_2, 0, 0));
        String logoUrl = home ? event.homeLogo : event.awayLogo;
        if (logoUrl != null && !logoUrl.isEmpty()) {
            ImageView logo = new ImageView(activity);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(3), dp(3), dp(3), dp(3));
            logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            logoBox.addView(logo, new FrameLayout.LayoutParams(MATCH, MATCH));
            images.load(logoUrl, logo);
        } else {
            TextView mono = tv(initials(home ? event.homeName : event.awayName), 9.5f, Ui.MUTED, true);
            mono.setGravity(Gravity.CENTER);
            logoBox.addView(mono, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        row.addView(logoBox, new LinearLayout.LayoutParams(dp(26), dp(26)));

        String name = home ? event.homeName : event.awayName;
        String score = home ? event.homeScore : event.awayScore;
        String record = home ? event.homeRecord : event.awayRecord;
        boolean winner = home ? event.homeWinner : event.awayWinner;
        boolean loser = event.isFinal() && !winner
                && (event.homeWinner || event.awayWinner);

        TextView nameView = tv(name, 14.5f, loser ? Ui.MUTED : Ui.TEXT, !loser);
        nameView.setMaxLines(1);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(nameView, 6.5f);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(nameWidth, WRAP);
        nameParams.leftMargin = dp(10);
        row.addView(nameView, nameParams);

        TextView valueView;
        int valueWidth;
        if (event.isLive() || event.isFinal()) {
            valueView = tv(score.isEmpty() ? "\u2013" : score, 15.5f, loser ? Ui.MUTED : Ui.TEXT, true);
            valueWidth = dp(38);
        } else {
            valueView = tv(record, 11.5f, Ui.MUTED, false);
            valueWidth = recordWidth(event.homeRecord, event.awayRecord);
        }
        valueView.setMaxLines(1);
        valueView.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(valueView, 7f);
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(valueWidth, WRAP);
        valueParams.leftMargin = dp(6);
        row.addView(valueView, valueParams);
        return row;
    }

    private void addFooter() {
        TextView footer = tv("Scores and schedules from ESPN. TV listings from LiveSoccerTV when ESPN has no channel. Team names and logos belong to their owners.",
                11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(0, 1.18f);
        add(content, footer, MATCH, WRAP, 0, 20, 0, 0);
    }

    private void openService(final ServiceCatalog.Service service) {
        Intent launch = null;
        try {
            launch = activity.getPackageManager().getLaunchIntentForPackage(service.pkg);
        } catch (Exception ignored) {
            // Treated as not installed below.
        }
        if (launch != null) {
            try {
                Toast.makeText(activity, "Opening " + service.name + ". Sign in there to watch.",
                        Toast.LENGTH_SHORT).show();
                activity.startActivity(launch);
                return;
            } catch (Exception ignored) {
                // Fall through to the website and store choices.
            }
        }
        // The app is not installed, or it is not offered in this region's store.
        showServiceFallback(service);
    }

    /** Chooses between the service website and Google Play when the app is not on the phone. */
    private void showServiceFallback(final ServiceCatalog.Service service) {
        new AlertDialog.Builder(activity)
                .setTitle(service.name)
                .setMessage("The " + service.name + " app is not installed on this phone, or it is "
                        + "not offered in your region.\n\nOpen the " + service.name
                        + " website to sign in and watch. You can also look for the app on Google Play.")
                .setPositiveButton("Open website", (dialog, which) -> openServiceWebsite(service))
                .setNeutralButton("Google Play", (dialog, which) -> openServiceStore(service))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openServiceWebsite(final ServiceCatalog.Service service) {
        try {
            Toast.makeText(activity, "Opening the " + service.name + " website. Sign in there to watch.",
                    Toast.LENGTH_SHORT).show();
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(service.webUrl));
            web.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(web);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open the " + service.name + " website.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void openServiceStore(final ServiceCatalog.Service service) {
        try {
            Toast.makeText(activity, "Get " + service.name + " on Google Play.", Toast.LENGTH_SHORT).show();
            Intent store = new Intent(Intent.ACTION_VIEW, Uri.parse(service.playUrl));
            store.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(store);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open Google Play.", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private static String stateText(SportsClient.Event event) {
        if (event.isLive()) {
            return "LIVE";
        }
        if (event.isFinal()) {
            return "FINAL";
        }
        return relativeDay(event.startMillis) + ", " + timeOfDay(event.startMillis);
    }

    private static String relativeDay(long millis) {
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        LocalDate date = dateTime.toLocalDate();
        LocalDate today = LocalDate.now();
        if (date.equals(today)) {
            return "Today";
        }
        if (date.equals(today.plusDays(1))) {
            return "Tomorrow";
        }
        if (date.equals(today.minusDays(1))) {
            return "Yesterday";
        }
        return dateTime.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()));
    }

    private static String timeOfDay(long millis) {
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return dateTime.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()));
    }

    private static String initials(String value) {
        String text = value == null ? "" : value.trim();
        String[] words = text.split("\\s+");
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                builder.append(Character.toUpperCase(word.charAt(0)));
                if (builder.length() == 2) {
                    break;
                }
            }
        }
        return builder.length() == 0 ? "?" : builder.toString();
    }

    private TextView tv(CharSequence value, float sizeSp, int color, boolean bold) {
        return Ui.text(activity, value, sizeSp, color, bold);
    }

    private void add(LinearLayout parent, View child, int width, int height,
                     int leftDp, int topDp, int rightDp, int bottomDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp));
        parent.addView(child, params);
    }

    private static int dp(float value) {
        return Ui.dp(value);
    }
}
