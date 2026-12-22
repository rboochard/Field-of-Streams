package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
    private static final int MAX_MY_GAMES = 15;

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
    private int teamSeq = 0;

    // My teams view: upcoming games for the favorite teams picked in Favorites.
    private boolean myTeamsView = false;
    private final List<Favorites.Team> favTeams = new ArrayList<>();
    private final List<SportsClient.Event> myGames = new ArrayList<>();
    private boolean myGamesLoading = false;
    private String myGamesError = "";
    private int myGamesSeq = 0;
    private String favTeamsKey = "";

    SportsPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        TextView title = tv("Sports", 25, Ui.TEXT, true);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refreshButton = Ui.button(activity, "Refresh", 12, Ui.BTN_SECONDARY);
        refreshButton.setOnClickListener(v -> refresh());
        header.addView(refreshButton, new LinearLayout.LayoutParams(WRAP, dp(38)));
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
        if (!loaded && !loading) {
            load();
        }
        boolean changed = reloadFavTeams();
        if (myTeamsView && changed && !myGamesLoading) {
            myGames.clear();
            myGamesError = "";
            loadMyTeamsGames();
        }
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
        myGamesSeq++;
        final int mySeq = myGamesSeq;
        final List<Favorites.Team> teams = new ArrayList<>(favTeams);
        if (teams.isEmpty()) {
            myGamesLoading = false;
            myGamesError = "";
            myGames.clear();
            if (myTeamsView) {
                render(true);
            }
            return;
        }
        myGamesLoading = true;
        myGamesError = "";
        if (myTeamsView) {
            render(true);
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
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != myGamesSeq) {
                                return;
                            }
                            myGamesLoading = false;
                            myGames.clear();
                            if (!ok) {
                                myGamesError = "Couldn't load upcoming games. Check your internet connection and try again.";
                            } else {
                                myGamesError = "";
                                myGames.addAll(result);
                            }
                            if (myTeamsView) {
                                render(true);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            myGamesLoading = false;
            myGamesError = "Couldn't load upcoming games. Try again.";
            if (myTeamsView) {
                render(true);
            }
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

    private void showMyTeams(boolean show) {
        if (myTeamsView == show) {
            return;
        }
        myTeamsView = show;
        openMenu = MENU_NONE;
        if (show) {
            reloadFavTeams();
            if (favTeams.isEmpty()) {
                myGamesSeq++;
                myGamesLoading = false;
                myGamesError = "";
                myGames.clear();
            } else {
                loadMyTeamsGames();
            }
        }
        render();
    }

    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        loaded = false;
        error = null;
        final int mySeq = ++seq;
        render();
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
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            loading = false;
                            if (failed != null || found == null) {
                                loaded = false;
                                error = "Couldn't load sports. Check your internet connection and try again.";
                            } else {
                                loaded = true;
                                events.clear();
                                events.addAll(found);
                            }
                            render();
                            if (loaded && !selectedTeamId.isEmpty()) {
                                SportsClient.League league = leagueForLabel(selectedLeague);
                                if (league != null) {
                                    loadTeamSchedule(league, selectedTeamId);
                                }
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            loading = false;
            error = "Couldn't load sports. Try again.";
            render();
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
        final int mySeq = ++teamSeq;
        teamLoading = true;
        teamError = "";
        teamEvents.clear();
        render();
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
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != teamSeq) {
                                return;
                            }
                            teamLoading = false;
                            if (failed != null || result == null) {
                                teamError = "Couldn't load games for " + selectedTeamName
                                        + ". Check your internet connection and try again.";
                            } else {
                                teamEvents.addAll(result);
                            }
                            render();
                        }
                    });
                }
            });
        } catch (Exception e) {
            teamLoading = false;
            teamError = "Couldn't load games for " + selectedTeamName + ". Try again.";
            render();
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
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        render(false);
    }

    private void render(boolean keepScroll) {
        final int oldScrollY = scroll.getScrollY();
        content.removeAllViews();

        TextView intro = tv(myTeamsView
                        ? "Upcoming games for your favorite teams. Tap Open to watch in the service app. Change teams in Favorites."
                        : "Live games and upcoming matchups from ESPN. Use League or Team to narrow the list. Watch buttons open the official app or website.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        content.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout.LayoutParams chipsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        chipsParams.topMargin = dp(10);
        content.addView(buildViewChips(), chipsParams);

        if (myTeamsView) {
            addMyTeamsSection();
            addFooter();
            final boolean keepMy = keepScroll;
            scroll.post(() -> scroll.scrollTo(0, keepMy ? oldScrollY : 0));
            return;
        }

        LinearLayout.LayoutParams menuParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        menuParams.topMargin = dp(12);
        content.addView(buildMenu(), menuParams);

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

        if (!selectedTeamId.isEmpty()) {
            addTeamSection();
            addFooter();
            final boolean keep = keepScroll;
            scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
            return;
        }

        Map<String, List<SportsClient.Event>> groups = new LinkedHashMap<>();
        for (SportsClient.Event event : events) {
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
                addEmptyCard("No games on the scoreboard right now",
                        "ESPN has no games for " + selectedLeague
                                + " in the next week. Try Refresh later, or choose an earlier date when the season starts.",
                        true);
            } else {
                for (SportsClient.Event event : leagueEvents) {
                    add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
                }
            }
        } else if (groups.isEmpty()) {
            addEmptyCard("No games on the scoreboard right now",
                    "Try Refresh later, or choose an earlier date when the season starts.",
                    false);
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

    private View buildViewChips() {
        HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView all = Ui.button(activity, "All sports", 12,
                myTeamsView ? Ui.BTN_SECONDARY : Ui.BTN_PRIMARY);
        all.setContentDescription("All sports" + (!myTeamsView ? ", selected" : ""));
        all.setOnClickListener(v -> showMyTeams(false));
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        allParams.rightMargin = dp(8);
        row.addView(all, allParams);

        TextView mine = Ui.button(activity, "My teams", 12,
                myTeamsView ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        mine.setContentDescription("My teams" + (myTeamsView ? ", selected" : ""));
        mine.setOnClickListener(v -> showMyTeams(true));
        row.addView(mine, new LinearLayout.LayoutParams(WRAP, WRAP));

        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        return scroller;
    }

    private void addMyTeamsSection() {
        addHeading("MY TEAMS", 16);
        if (favTeams.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite teams yet", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Pick the teams you follow in Favorites. Their next games then show here.",
                    12.5f, Ui.MUTED, false);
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
            card.addView(tv("Couldn't load upcoming games", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(myGamesError, 13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            TextView retry = Ui.button(activity, "Try again", 12, Ui.BTN_SECONDARY);
            retry.setOnClickListener(v -> loadMyTeamsGames());
            add(card, retry, WRAP, dp(40), 0, 12, 0, 0);
            add(content, card, MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        if (myGames.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No upcoming games found", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("ESPN has no scheduled games for your teams right now. Check again later.",
                    12.5f, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(content, card, MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        for (SportsClient.Event event : myGames) {
            add(content, buildMyGameCard(event), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private LinearLayout buildMyGameCard(final SportsClient.Event event) {
        LinearLayout card = cardBox();
        card.setPadding(dp(13), dp(12), dp(13), dp(12));

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int stateColor = event.isLive() ? Ui.RED : Ui.ACCENT;
        TextView chip = tv(stateText(event), 10.5f, stateColor, true);
        chip.setLetterSpacing(0.05f);
        chip.setSingleLine(true);
        chip.setPadding(dp(8), dp(4), dp(8), dp(4));
        chip.setBackground(Ui.rounded(7, Ui.withAlpha(stateColor, 0.16f), 0, 0));
        top.addView(chip, new LinearLayout.LayoutParams(WRAP, WRAP));
        View spacer = new View(activity);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(tv(event.leagueLabel.toUpperCase(Locale.US), 10.5f, Ui.DIM, true),
                new LinearLayout.LayoutParams(WRAP, WRAP));
        card.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView matchup = tv(event.awayName + " at " + event.homeName, 15, Ui.TEXT, true);
        matchup.setMaxLines(2);
        matchup.setEllipsize(TextUtils.TruncateAt.END);
        add(card, matchup, MATCH, WRAP, 0, 9, 0, 0);

        StringBuilder following = new StringBuilder();
        for (Favorites.Team fav : favTeams) {
            if (!fav.leaguePath.equals(event.leaguePath)) {
                continue;
            }
            if (fav.id.equals(event.homeId) || fav.id.equals(event.awayId)) {
                if (following.length() > 0) {
                    following.append(", ");
                }
                following.append(fav.name);
            }
        }
        if (following.length() > 0) {
            add(card, tv("Following: " + following, 11.5f, Ui.ACCENT, false),
                    MATCH, WRAP, 0, 4, 0, 0);
        }

        String broadcastLine = event.broadcasts.isEmpty()
                ? "TV listing not available"
                : "TV: " + TextUtils.join(" \u00B7 ", event.broadcasts);
        TextView broadcastView = tv(broadcastLine, 11.5f,
                event.broadcasts.isEmpty() ? Ui.DIM : Ui.MUTED, false);
        broadcastView.setSingleLine(true);
        broadcastView.setEllipsize(TextUtils.TruncateAt.END);
        add(card, broadcastView, MATCH, WRAP, 0, 9, 0, 0);

        if (!event.watchServices.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (ServiceCatalog.Service service : event.watchServices) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(service.name);
            }
            add(card, tv("Watch on: " + names, 11.5f, Ui.GREEN, true),
                    MATCH, WRAP, 0, 3, 0, 0);

            int count = Math.min(2, event.watchServices.size());
            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END);
            for (int i = 0; i < count; i++) {
                final ServiceCatalog.Service service = event.watchServices.get(i);
                boolean primary = i == 0;
                TextView button = Ui.button(activity, "Open " + service.name, 11.5f,
                        primary ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
                button.setOnClickListener(v -> openService(service));
                LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(WRAP, dp(38));
                if (i > 0) {
                    buttonParams.leftMargin = dp(8);
                }
                actions.addView(button, buttonParams);
            }
            add(card, actions, MATCH, WRAP, 0, 8, 0, 0);
        } else {
            add(card, tv("No streaming app is listed for this game.", 11.5f, Ui.DIM, false),
                    MATCH, WRAP, 0, 3, 0, 0);
        }
        return card;
    }

    private void addTeamSection() {
        addHeading((selectedLeague + "  \u00B7  " + selectedTeamName).toUpperCase(Locale.US), 20);
        if (teamLoading) {
            content.addView(buildLoading(), new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        if (!teamError.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("Couldn't load games", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(teamError, 13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            TextView retry = Ui.button(activity, "Try again", 13, Ui.BTN_PRIMARY);
            retry.setOnClickListener(v -> {
                SportsClient.League league = leagueForLabel(selectedLeague);
                if (league != null) {
                    loadTeamSchedule(league, selectedTeamId);
                }
            });
            add(card, retry, WRAP, dp(40), 0, 14, 0, 0);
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
        for (SportsClient.Event event : teamEvents) {
            add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private void addHeading(String text, int topDp) {
        TextView heading = tv(text, 11.5f, Ui.ACCENT, true);
        heading.setLetterSpacing(0.12f);
        add(content, heading, MATCH, WRAP, 0, topDp, 0, 0);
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
            add(card, clear, WRAP, dp(40), 0, 14, 0, 0);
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
        buttons.addView(leagueButton, new LinearLayout.LayoutParams(0, dp(40), 1f));

        String teamValue = selectedTeamId.isEmpty() ? "All teams" : selectedTeamName;
        TextView teamButton = SportsMenu.button(activity, "Team", teamValue, openMenu == MENU_TEAM);
        teamButton.setContentDescription("Team menu. Current choice: " + teamValue);
        teamButton.setOnClickListener(v -> toggleMenu(MENU_TEAM));
        LinearLayout.LayoutParams teamParams = new LinearLayout.LayoutParams(0, dp(40), 1f);
        teamParams.leftMargin = dp(8);
        buttons.addView(teamButton, teamParams);
        box.addView(buttons, new LinearLayout.LayoutParams(MATCH, WRAP));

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
        if (selectedLeague.isEmpty()) {
            panel.addView(SportsMenu.sectionLabel(activity, "CHOOSE A LEAGUE FIRST"),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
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
        top.addView(change, new LinearLayout.LayoutParams(WRAP, dp(32)));
        panel.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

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
            add(panel, retry, WRAP, dp(38), 0, 8, 0, 0);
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
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(MATCH, dp(40));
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
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(40));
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
        TextView retry = Ui.button(activity, "Try again", 13, Ui.BTN_PRIMARY);
        retry.setOnClickListener(v -> load());
        add(card, retry, WRAP, dp(40), 0, 14, 0, 0);
        return card;
    }

    private LinearLayout buildEventCard(final SportsClient.Event event) {
        LinearLayout card = cardBox();
        card.setPadding(dp(13), dp(12), dp(13), dp(12));

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        int stateColor = event.isLive() ? Ui.RED : event.isFinal() ? Ui.MUTED : Ui.ACCENT;
        TextView chip = tv(stateText(event), 10.5f, stateColor, true);
        chip.setLetterSpacing(0.05f);
        chip.setSingleLine(true);
        chip.setPadding(dp(8), dp(4), dp(8), dp(4));
        chip.setBackground(Ui.rounded(7, Ui.withAlpha(stateColor, 0.16f), 0, 0));
        top.addView(chip, new LinearLayout.LayoutParams(WRAP, WRAP));

        View spacer = new View(activity);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        String detail = "";
        if (event.isLive() || event.isFinal()) {
            if (!event.shortDetail.isEmpty()
                    && !event.shortDetail.equalsIgnoreCase(event.statusLabel)
                    && !"final".equalsIgnoreCase(event.shortDetail)) {
                detail = event.shortDetail;
            }
        }
        if (!detail.isEmpty()) {
            TextView detailView = tv(detail, 11.5f, event.isLive() ? Ui.RED : Ui.MUTED, true);
            detailView.setSingleLine(true);
            detailView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            detailParams.leftMargin = dp(8);
            top.addView(detailView, detailParams);
        }
        card.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        int nameWidth = sharedTeamNameWidth(event);
        card.addView(buildTeamRow(event, true, nameWidth), teamRowParams(8));
        card.addView(buildTeamRow(event, false, nameWidth), teamRowParams(4));

        String broadcastLine = event.broadcasts.isEmpty()
                ? "TV listing not available"
                : TextUtils.join(" \u00B7 ", event.broadcasts);
        TextView broadcastView = tv(broadcastLine, 11, event.broadcasts.isEmpty() ? Ui.DIM : Ui.MUTED, false);
        broadcastView.setSingleLine(true);
        broadcastView.setEllipsize(TextUtils.TruncateAt.END);

        int count = Math.min(2, event.watchServices.size());
        if (count == 1) {
            // One watch button: keep the TV line on the left and the button on the right.
            LinearLayout footer = new LinearLayout(activity);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.addView(broadcastView, new LinearLayout.LayoutParams(0, WRAP, 1f));

            final ServiceCatalog.Service service = event.watchServices.get(0);
            TextView button = Ui.button(activity, "Open " + service.name, 11.5f, Ui.BTN_PRIMARY);
            button.setOnClickListener(v -> openService(service));
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(WRAP, dp(38));
            buttonParams.leftMargin = dp(10);
            footer.addView(button, buttonParams);
            add(card, footer, MATCH, WRAP, 0, 8, 0, 0);
        } else {
            add(card, broadcastView, MATCH, WRAP, 0, 9, 0, 0);
        }

        if (count == 2) {
            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END);
            for (int i = 0; i < 2; i++) {
                final ServiceCatalog.Service service = event.watchServices.get(i);
                boolean primary = i == 0;
                TextView button = Ui.button(activity, "Open " + service.name, 11.5f,
                        primary ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
                button.setOnClickListener(v -> openService(service));
                LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(WRAP, dp(38));
                if (i > 0) {
                    buttonParams.leftMargin = dp(8);
                }
                actions.addView(button, buttonParams);
            }
            add(card, actions, MATCH, WRAP, 0, 8, 0, 0);
        }
        return card;
    }

    /** Width of the longer team name, so both scores line up right next to the names. */
    private int sharedTeamNameWidth(SportsClient.Event event) {
        TextView probe = tv("", 14.5f, Ui.TEXT, true);
        float widest = Math.max(probe.getPaint().measureText(safe(event.homeName)),
                probe.getPaint().measureText(safe(event.awayName)));
        float cap = activity.getResources().getDisplayMetrics().widthPixels * 0.46f;
        return (int) Math.min(Math.ceil(widest) + dp(2), cap);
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
        logoBox.setBackground(Ui.rounded(13, Ui.SURFACE_2, 0, 0));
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
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(nameWidth, WRAP);
        nameParams.leftMargin = dp(10);
        row.addView(nameView, nameParams);

        TextView valueView;
        if (event.isLive() || event.isFinal()) {
            valueView = tv(score.isEmpty() ? "\u2013" : score, 15.5f, loser ? Ui.MUTED : Ui.TEXT, true);
        } else {
            valueView = tv(record, 11.5f, Ui.MUTED, false);
        }
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(dp(46), WRAP);
        valueParams.leftMargin = dp(8);
        row.addView(valueView, valueParams);
        return row;
    }

    private void addFooter() {
        TextView footer = tv("Scores and schedules from ESPN. Team names and logos belong to their owners.",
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
                // Fall through to the store page.
            }
        }
        try {
            Toast.makeText(activity, "Get " + service.name + " to watch.", Toast.LENGTH_SHORT).show();
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(service.playUrl)));
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open " + service.name + ".", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(16, Ui.SURFACE, 1, Ui.OUTLINE));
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
