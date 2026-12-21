package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Favorites tab: pick teams, movies, and shows. Shows upcoming games for the
 * picked teams and where the picked movies and shows can be watched.
 */
final class FavoritesPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PICKER_LIMIT = 60;
    private static final int MAX_GAMES = 15;
    private static final int VIEW_GAMES = 0;
    private static final int VIEW_TEAMS = 1;
    private static final int VIEW_TITLES = 2;

    interface Listener {
        void openTitle(JustWatchClient.Title title);
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final ExecutorService pool;
    private final Handler main;
    private final Listener listener;
    private final ImageLoader images = ImageLoader.get();

    private final LinearLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;

    private String country;
    private String language;
    private String regionPhrase;

    private final List<Favorites.Team> favTeams = new ArrayList<>();
    private final List<Favorites.Title> favTitles = new ArrayList<>();
    private final Map<String, JustWatchClient.Title> availability = new HashMap<>();
    private final Set<String> availLoading = new HashSet<>();
    private final Set<String> availError = new HashSet<>();
    private final Set<String> availMissing = new HashSet<>();

    private boolean loaded = false;
    private boolean favoritesDirty = false;
    private boolean regionDirty = false;
    private int favView = VIEW_GAMES;
    private boolean gamesStale = false;

    private List<SportsClient.Event> games = new ArrayList<>();
    private boolean gamesLoading = false;
    private String gamesError = "";
    private int gamesSeq = 0;
    private int availSeq = 0;

    private String addSearchQuery = "";
    private List<JustWatchClient.Title> addResults = null;
    private boolean addSearching = false;
    private String addError = "";
    private int addSeq = 0;

    private List<SportsClient.Team> allTeams = null;
    private boolean teamsLoading = false;
    private String teamsError = "";
    private boolean pickerOpen = false;
    private String pickerLeague = "";
    private String pickerFilter = "";
    private boolean teamsChangedInPicker = false;

    FavoritesPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main,
                  String country, String language, String regionPhrase, Listener listener) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;
        this.country = country;
        this.language = language;
        this.regionPhrase = regionPhrase;
        this.listener = listener;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        header.addView(tv("Favorites", 25, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refresh = tv("Refresh", 12, Ui.ACCENT, true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(dp(13), 0, dp(13), 0);
        refresh.setBackground(Ui.ripple(Ui.rounded(16, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x33FFFFFF));
        refresh.setOnClickListener(v -> refreshAll());
        header.addView(refresh, new LinearLayout.LayoutParams(WRAP, dp(36)));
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
        if (pickerOpen) {
            if (allTeams == null && !teamsLoading && teamsError.isEmpty()) {
                loadAllTeams();
            }
            render(true);
            return;
        }
        reloadFavorites();
        if (!loaded || favoritesDirty) {
            favoritesDirty = false;
            loaded = true;
            regionDirty = false;
            loadAvailability();
            if (favView == VIEW_GAMES) {
                gamesStale = false;
                loadGames();
            } else {
                gamesStale = true;
            }
            render();
        } else if (regionDirty) {
            regionDirty = false;
            loadAvailability();
            render(true);
        } else {
            if (favView == VIEW_GAMES && gamesStale) {
                gamesStale = false;
                loadGames();
            }
            render(true);
        }
    }

    void setRegion(String newCountry, String newLanguage, String newRegionPhrase) {
        if (newCountry == null) {
            return;
        }
        boolean changed = !newCountry.equals(country) || !newLanguage.equals(language);
        country = newCountry;
        language = newLanguage;
        regionPhrase = newRegionPhrase;
        if (changed) {
            regionDirty = true;
        }
    }

    /** Call after a favorite is added or removed outside this tab. */
    void notifyFavoritesChanged() {
        favoritesDirty = true;
    }

    boolean handleBack() {
        if (pickerOpen) {
            closePicker();
            return true;
        }
        return false;
    }

    void shutdown() {
        gamesSeq++;
        availSeq++;
        addSeq++;
    }

    private void refreshAll() {
        reloadFavorites();
        if (pickerOpen) {
            allTeams = null;
            teamsError = "";
            loadAllTeams();
            render(true);
            return;
        }
        loadAvailability();
        if (favView == VIEW_GAMES) {
            gamesStale = false;
            loadGames();
        } else {
            gamesStale = true;
        }
        render(true);
    }

    // ---------------------------------------------------------------------
    // Data loading
    // ---------------------------------------------------------------------

    private void reloadFavorites() {
        favTeams.clear();
        favTeams.addAll(Favorites.loadTeams(prefs));
        favTitles.clear();
        favTitles.addAll(Favorites.loadTitles(prefs));
    }

    private static SportsClient.League leagueForPath(String path) {
        for (SportsClient.League league : SportsClient.LEAGUES) {
            if (league.path.equals(path)) {
                return league;
            }
        }
        return null;
    }

    private void loadGames() {
        gamesSeq++;
        final int mySeq = gamesSeq;
        final List<Favorites.Team> teams = new ArrayList<>(favTeams);
        if (teams.isEmpty()) {
            gamesLoading = false;
            gamesError = "";
            games.clear();
            return;
        }
        gamesLoading = true;
        gamesError = "";
        if (!pickerOpen && favView == VIEW_GAMES) {
            render(true);
        }
        try {
            pool.execute(() -> {
                ExecutorService inner = Executors.newFixedThreadPool(8);
                List<Future<List<SportsClient.Event>>> futures = new ArrayList<>();
                Map<String, List<Favorites.Team>> byLeague = new java.util.LinkedHashMap<>();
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
                while (upcoming.size() > MAX_GAMES) {
                    upcoming.remove(upcoming.size() - 1);
                }
                final boolean ok = anySuccess;
                final List<SportsClient.Event> result = upcoming;
                main.post(() -> {
                    if (mySeq != gamesSeq) {
                        return;
                    }
                    gamesLoading = false;
                    games.clear();
                    if (!ok) {
                        gamesError = "Couldn't load upcoming games. Check your internet connection and try again.";
                    } else {
                        gamesError = "";
                        games.addAll(result);
                    }
                    if (!pickerOpen && favView == VIEW_GAMES) {
                        render(true);
                    }
                });
            });
        } catch (Exception e) {
            gamesLoading = false;
            gamesError = "Couldn't load upcoming games. Try again.";
            if (!pickerOpen && favView == VIEW_GAMES) {
                render(true);
            }
        }
    }

    private void loadAvailability() {
        availSeq++;
        final int mySeq = availSeq;
        availability.clear();
        availLoading.clear();
        availError.clear();
        availMissing.clear();
        if (favTitles.isEmpty()) {
            return;
        }
        final String usedCountry = country;
        final String usedLanguage = language;
        final List<Favorites.Title> titles = new ArrayList<>(favTitles);
        for (Favorites.Title fav : titles) {
            availLoading.add(fav.key());
        }
        if (!pickerOpen && favView == VIEW_TITLES) {
            render(true);
        }
        for (final Favorites.Title fav : titles) {
            final String key = fav.key();
            try {
                pool.execute(() -> {
                    JustWatchClient.Title match = null;
                    boolean failed = false;
                    try {
                        List<JustWatchClient.Title> results =
                                JustWatchClient.search(fav.title, usedCountry, usedLanguage, "");
                        match = bestMatch(results, fav);
                    } catch (Exception e) {
                        failed = true;
                    }
                    final JustWatchClient.Title found = match;
                    final boolean error = failed;
                    main.post(() -> {
                        if (mySeq != availSeq) {
                            return;
                        }
                        availLoading.remove(key);
                        if (error) {
                            availError.add(key);
                        } else if (found != null) {
                            availability.put(key, found);
                        } else {
                            availMissing.add(key);
                        }
                        if (!pickerOpen && favView == VIEW_TITLES) {
                            render(true);
                        }
                    });
                });
            } catch (Exception e) {
                availLoading.remove(key);
                availError.add(key);
            }
        }
    }

    private static JustWatchClient.Title bestMatch(List<JustWatchClient.Title> results,
                                                   Favorites.Title fav) {
        if (results == null) {
            return null;
        }
        String wanted = normalize(fav.title);
        JustWatchClient.Title loose = null;
        for (JustWatchClient.Title item : results) {
            if (item.id != null && !item.id.isEmpty() && item.id.equals(fav.id)) {
                return item;
            }
            if (normalize(item.title).equals(wanted)) {
                if (item.year == 0 || fav.year == 0 || item.year == fav.year) {
                    return item;
                }
                if (loose == null) {
                    loose = item;
                }
            }
        }
        return loose;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    private void loadAllTeams() {
        if (teamsLoading) {
            return;
        }
        teamsLoading = true;
        teamsError = "";
        render(true);
        try {
            pool.execute(() -> {
                List<SportsClient.Team> found = null;
                boolean failed = false;
                try {
                    found = SportsClient.fetchAllTeams();
                } catch (Exception e) {
                    failed = true;
                }
                final List<SportsClient.Team> result = found;
                final boolean error = failed;
                main.post(() -> {
                    teamsLoading = false;
                    if (error || result == null) {
                        teamsError = "Couldn't load teams. Check your internet connection and try again.";
                    } else {
                        allTeams = result;
                        teamsError = "";
                    }
                    render(true);
                });
            });
        } catch (Exception e) {
            teamsLoading = false;
            teamsError = "Couldn't load teams. Try again.";
            render(true);
        }
    }

    private void searchToAdd(final String rawQuery) {
        final String query = rawQuery == null ? "" : rawQuery.trim();
        addSearchQuery = query;
        addSeq++;
        final int mySeq = addSeq;
        if (query.isEmpty()) {
            addSearching = false;
            addError = "";
            addResults = null;
            render(true);
            return;
        }
        addSearching = true;
        addError = "";
        addResults = null;
        render(true);
        try {
            pool.execute(() -> {
                List<JustWatchClient.Title> found = null;
                boolean failed = false;
                try {
                    found = JustWatchClient.search(query, country, language, "");
                } catch (Exception e) {
                    failed = true;
                }
                final List<JustWatchClient.Title> result = found;
                final boolean error = failed;
                main.post(() -> {
                    if (mySeq != addSeq) {
                        return;
                    }
                    addSearching = false;
                    if (error || result == null) {
                        addError = "Couldn't search titles. Check your internet connection and try again.";
                    } else {
                        addError = "";
                        addResults = result.size() > 6
                                ? new ArrayList<>(result.subList(0, 6)) : result;
                    }
                    render(true);
                });
            });
        } catch (Exception e) {
            addSearching = false;
            addError = "Couldn't search titles. Try again.";
            render(true);
        }
    }

    private void pruneAvailability() {
        Set<String> keys = new HashSet<>();
        for (Favorites.Title fav : favTitles) {
            keys.add(fav.key());
        }
        availability.keySet().retainAll(keys);
        availLoading.retainAll(keys);
        availError.retainAll(keys);
        availMissing.retainAll(keys);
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
        renderMain(content);
        TextView footer = tv("Schedules come from ESPN. Availability data comes from JustWatch. Some links may be affiliate links.",
                11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(0, 1.18f);
        add(content, footer, MATCH, WRAP, 0, 22, 0, 0);
        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    private void renderMain(LinearLayout parent) {
        renderTopFilters(parent);
        if (favView == VIEW_GAMES) {
            renderGamesView(parent);
        } else if (favView == VIEW_TEAMS) {
            if (pickerOpen) {
                renderPicker(parent);
            } else {
                renderTeamsView(parent);
            }
        } else {
            renderTitlesView(parent);
        }
    }

    private void renderTopFilters(LinearLayout parent) {
        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(4));
        addSelectableChip(scroller, row, "Upcoming games", favView == VIEW_GAMES,
                () -> setFavView(VIEW_GAMES));
        addSelectableChip(scroller, row, "Teams", favView == VIEW_TEAMS,
                () -> setFavView(VIEW_TEAMS));
        addSelectableChip(scroller, row, "Movies & shows", favView == VIEW_TITLES,
                () -> setFavView(VIEW_TITLES));
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void setFavView(int view) {
        if (pickerOpen) {
            pickerOpen = false;
            reloadFavorites();
            if (teamsChangedInPicker) {
                teamsChangedInPicker = false;
                gamesStale = true;
            }
        }
        if (favView == view && view != VIEW_TEAMS) {
            return;
        }
        favView = view;
        if (view == VIEW_GAMES && gamesStale) {
            gamesStale = false;
            games.clear();
            gamesError = "";
            loadGames();
        }
        render();
    }

    private void renderGamesView(LinearLayout parent) {
        TextView intro = tv("Upcoming games for your favorite teams. Tap Open to watch in the service app.",
                13, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        if (favTeams.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite teams yet", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Pick the teams you follow. This tab then shows their next games and where to watch them.",
                    12.5f, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            TextView choose = pillButton("Choose teams", true);
            choose.setOnClickListener(v -> openPicker());
            add(card, choose, MATCH, dp(42), 0, 12, 0, 0);
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
            return;
        }

        if (gamesLoading && games.isEmpty()) {
            add(parent, tv("Loading upcoming games\u2026", 13, Ui.MUTED, false),
                    MATCH, WRAP, 0, 14, 0, 0);
            return;
        }
        if (!gamesError.isEmpty() && games.isEmpty()) {
            add(parent, messageCard("Couldn't load upcoming games", gamesError,
                    "Try again", () -> loadGames()), MATCH, WRAP, 0, 12, 0, 0);
            return;
        }
        if (games.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No upcoming games found", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("ESPN has no scheduled games for your teams right now. Check again later.",
                    12.5f, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(parent, card, MATCH, WRAP, 0, 10, 0, 0);
        } else {
            for (SportsClient.Event event : games) {
                add(parent, buildGameCard(event), MATCH, WRAP, 0, 9, 0, 0);
            }
        }
        TextView edit = pillButton("Change teams", false);
        edit.setOnClickListener(v -> setFavView(VIEW_TEAMS));
        add(parent, edit, MATCH, dp(42), 0, 14, 0, 0);
    }

    private void renderTeamsView(LinearLayout parent) {
        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, dp(4));
        addSelectableChip(scroller, row, "My teams (" + favTeams.size() + ")", true,
                () -> { });
        addSelectableChip(scroller, row, "Add teams", false, () -> openPicker());
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView intro = tv("Your teams show upcoming games. Use Add teams to pick teams from every league, including soccer.",
                13, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 8, 0, 0);

        if (favTeams.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite teams yet", 15.5f, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Pick the teams you follow. Their next games then show under Upcoming games.",
                    12.5f, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            TextView add = pillButton("Add teams", true);
            add.setOnClickListener(v -> openPicker());
            add(card, add, MATCH, dp(42), 0, 12, 0, 0);
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
            return;
        }

        LinearLayout card = cardBox();
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        for (final Favorites.Team team : favTeams) {
            LinearLayout rowView = new LinearLayout(activity);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setPadding(0, dp(6), 0, dp(6));

            FrameLayout logoBox = new FrameLayout(activity);
            logoBox.setBackground(Ui.rounded(13, Ui.SURFACE_2, 0, 0));
            if (team.logo != null && !team.logo.isEmpty()) {
                ImageView logo = new ImageView(activity);
                logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                logo.setPadding(dp(3), dp(3), dp(3), dp(3));
                logoBox.addView(logo, new FrameLayout.LayoutParams(MATCH, MATCH));
                images.load(team.logo, logo);
            } else {
                TextView mono = tv(initials(team.name), 9.5f, Ui.MUTED, true);
                mono.setGravity(Gravity.CENTER);
                logoBox.addView(mono, new FrameLayout.LayoutParams(MATCH, MATCH));
            }
            rowView.addView(logoBox, new LinearLayout.LayoutParams(dp(30), dp(30)));

            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
            columnParams.leftMargin = dp(10);
            rowView.addView(column, columnParams);

            TextView name = tv(team.name, 14.5f, Ui.TEXT, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
            add(column, tv(team.leagueLabel, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

            TextView remove = tv("Remove", 11.5f, Ui.DIM, true);
            remove.setPadding(dp(8), dp(6), dp(8), dp(6));
            remove.setBackground(Ui.ripple(Ui.rounded(10, Color.TRANSPARENT, 0, 0), 0x22FFFFFF));
            remove.setOnClickListener(v -> removeTeam(team));
            rowView.addView(remove, new LinearLayout.LayoutParams(WRAP, WRAP));
            card.addView(rowView, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        TextView add = pillButton("Add teams", true);
        add.setOnClickListener(v -> openPicker());
        add(card, add, MATCH, dp(40), 0, 8, 0, 4);
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
    }

    private TextView addSelectableChip(final HorizontalScrollView scroller, LinearLayout row,
                                       String label, boolean selected, final Runnable onClick) {
        TextView chip = tv(label, 13, selected ? Ui.ON_ACCENT : Ui.MUTED, true);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(15), dp(8), dp(15), dp(8));
        chip.setBackground(selected
                ? Ui.rounded(18, Ui.ACCENT, 0, 0)
                : Ui.ripple(Ui.rounded(18, Ui.SURFACE, 1, Ui.OUTLINE), 0x22FFFFFF));
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> onClick.run());
        if (selected) {
            chip.post(() -> scroller.scrollTo(Math.max(0, chip.getLeft() - dp(16)), 0));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.rightMargin = dp(8);
        row.addView(chip, params);
        return chip;
    }

    private void renderTitlesView(LinearLayout parent) {
        TextView intro = tv("Add favorite movies and shows. See where they are streaming in your region. Tap a favorite for all offers.",
                13, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText input = new EditText(activity);
        input.setHint("Add a movie or show");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setSelectAllOnFocus(false);
        input.setText(addSearchQuery);
        input.setBackground(Ui.rounded(15, Ui.SURFACE_2, 1, Ui.OUTLINE));
        input.setPadding(dp(14), 0, dp(10), 0);
        input.setContentDescription("Search a movie or show to add as a favorite");
        input.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || enter) {
                addSearchQuery = input.getText().toString().trim();
                hideKeyboard(input);
                searchToAdd(addSearchQuery);
                return true;
            }
            return false;
        });
        searchRow.addView(input, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView searchButton = tv("Search", 13.5f, Ui.ON_ACCENT, true);
        searchButton.setGravity(Gravity.CENTER);
        searchButton.setPadding(dp(14), 0, dp(14), 0);
        searchButton.setBackground(Ui.ripple(Ui.rounded(14, Ui.ACCENT, 0, 0), 0x33000000));
        searchButton.setOnClickListener(v -> {
            addSearchQuery = input.getText().toString().trim();
            hideKeyboard(input);
            searchToAdd(addSearchQuery);
        });
        LinearLayout.LayoutParams searchButtonParams = new LinearLayout.LayoutParams(WRAP, dp(48));
        searchButtonParams.leftMargin = dp(8);
        searchRow.addView(searchButton, searchButtonParams);
        add(parent, searchRow, MATCH, WRAP, 0, 9, 0, 0);

        if (addSearching) {
            add(parent, tv("Searching titles\u2026", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 10, 0, 0);
        } else if (!addError.isEmpty()) {
            add(parent, messageCard("Couldn't search titles", addError, "Try again",
                    () -> searchToAdd(addSearchQuery)), MATCH, WRAP, 0, 9, 0, 0);
        } else if (addResults != null) {
            if (addResults.isEmpty()) {
                add(parent, tv("No titles found for \u201C" + addSearchQuery + "\u201D.", 12.5f, Ui.MUTED, false),
                        MATCH, WRAP, 0, 10, 0, 0);
            } else {
                for (final JustWatchClient.Title result : addResults) {
                    add(parent, buildAddRow(result), MATCH, WRAP, 0, 8, 0, 0);
                }
            }
        }

        if (favTitles.isEmpty()) {
            add(parent, tv("No favorite movies or shows yet. Search above to add one, or tap Add to favorites on any title.",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 12, 0, 0);
        } else {
            add(parent, heading("YOUR FAVORITES"), MATCH, WRAP, 0, 16, 0, 0);
            for (final Favorites.Title fav : favTitles) {
                add(parent, buildFavoriteTitleCard(fav), MATCH, WRAP, 0, 9, 0, 0);
            }
        }
    }

    private LinearLayout buildGameCard(final SportsClient.Event event) {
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

            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            int count = Math.min(2, event.watchServices.size());
            for (int i = 0; i < count; i++) {
                final ServiceCatalog.Service service = event.watchServices.get(i);
                boolean primary = i == 0;
                TextView button = tv("Open " + service.name, 12.5f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
                button.setGravity(Gravity.CENTER);
                button.setSingleLine(true);
                button.setEllipsize(TextUtils.TruncateAt.END);
                button.setBackground(primary
                        ? Ui.ripple(Ui.rounded(11, Ui.ACCENT, 0, 0), 0x33000000)
                        : Ui.ripple(Ui.rounded(11, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x22FFFFFF));
                button.setOnClickListener(v -> openService(service));
                LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(0, dp(38), 1f);
                if (i > 0) {
                    buttonParams.leftMargin = dp(8);
                }
                actions.addView(button, buttonParams);
            }
            add(card, actions, MATCH, WRAP, 0, 9, 0, 0);
        } else {
            add(card, tv("No streaming app is listed for this game.", 11.5f, Ui.DIM, false),
                    MATCH, WRAP, 0, 3, 0, 0);
        }
        return card;
    }

    private LinearLayout buildAddRow(final JustWatchClient.Title title) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.ripple(Ui.rounded(16, Ui.SURFACE, 1, Ui.OUTLINE), 0x22FFFFFF));
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            if (listener != null) {
                listener.openTitle(title);
            }
        });

        row.addView(posterBox(title.posterUrl, title.title, dp(46), dp(64)),
                new LinearLayout.LayoutParams(dp(46), dp(64)));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(11);
        row.addView(column, columnParams);

        TextView name = tv(title.title, 14, Ui.TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        add(column, tv(metaText(title), 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        final boolean favorite = Favorites.isTitleFavorite(prefs, title);
        TextView toggle = tv(favorite ? "\u2713 Added" : "Add", 12, favorite ? Ui.ON_ACCENT : Ui.TEXT, true);
        toggle.setGravity(Gravity.CENTER);
        toggle.setPadding(dp(11), 0, dp(11), 0);
        toggle.setBackground(favorite
                ? Ui.ripple(Ui.rounded(12, Ui.ACCENT, 0, 0), 0x33000000)
                : Ui.ripple(Ui.rounded(12, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x22FFFFFF));
        toggle.setOnClickListener(v -> toggleFavoriteTitle(title));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        toggleParams.leftMargin = dp(8);
        row.addView(toggle, toggleParams);
        return row;
    }

    private LinearLayout buildFavoriteTitleCard(final Favorites.Title fav) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.ripple(Ui.rounded(16, Ui.SURFACE, 1, Ui.OUTLINE), 0x22FFFFFF));
        card.setPadding(dp(11), dp(11), dp(11), dp(11));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> openFavorite(fav));

        card.addView(posterBox(fav.posterUrl, fav.title, dp(58), dp(86)),
                new LinearLayout.LayoutParams(dp(58), dp(86)));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        card.addView(column, columnParams);

        TextView name = tv(fav.title, 15, Ui.TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));

        String meta = (fav.year > 0 ? fav.year + " \u00B7 " : "")
                + (fav.isShow() ? "TV show" : "Movie");
        add(column, tv(meta, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        addAvailability(column, fav);

        TextView remove = tv("Remove", 11.5f, Ui.DIM, true);
        remove.setPadding(dp(6), dp(6), dp(6), dp(6));
        remove.setBackground(Ui.ripple(Ui.rounded(10, Color.TRANSPARENT, 0, 0), 0x22FFFFFF));
        remove.setOnClickListener(v -> removeFavoriteTitle(fav));
        add(column, remove, WRAP, WRAP, 0, 6, 0, 0);
        return card;
    }

    private void addAvailability(LinearLayout column, Favorites.Title fav) {
        String key = fav.key();
        if (availLoading.contains(key) || (!availability.containsKey(key)
                && !availError.contains(key) && !availMissing.contains(key))) {
            add(column, tv("Checking where to watch\u2026", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
            return;
        }
        if (availError.contains(key)) {
            add(column, tv("Couldn't check where to watch.", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
            return;
        }
        if (availMissing.contains(key)) {
            add(column, tv("Not found in " + regionPhrase + ".", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
            return;
        }
        JustWatchClient.Title match = availability.get(key);
        if (match == null) {
            add(column, tv("Checking where to watch\u2026", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
            return;
        }
        if (match.offers.isEmpty()) {
            add(column, tv("Not streaming in " + regionPhrase + " right now.", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
            return;
        }
        Set<String> unique = new LinkedHashSet<>();
        List<JustWatchClient.Offer> summary = new ArrayList<>();
        for (JustWatchClient.Offer offer : match.offers) {
            if (unique.add(offer.service)) {
                summary.add(offer);
            }
        }
        LinearLayout badges = new LinearLayout(activity);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER_VERTICAL);
        int shown = Math.min(3, summary.size());
        for (int i = 0; i < shown; i++) {
            JustWatchClient.Offer offer = summary.get(i);
            int color = categoryColor(offer.rank);
            TextView badge = tv(offer.service, 10, color, true);
            badge.setSingleLine(true);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            badge.setMaxWidth(dp(96));
            badge.setPadding(dp(8), dp(4), dp(8), dp(4));
            badge.setBackground(Ui.rounded(7, Ui.withAlpha(color, 0.16f), 0, 0));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            badgeParams.rightMargin = dp(5);
            badges.addView(badge, badgeParams);
        }
        if (summary.size() > shown) {
            badges.addView(tv("+" + (summary.size() - shown), 10, Ui.DIM, true),
                    new LinearLayout.LayoutParams(WRAP, WRAP));
        }
        add(column, badges, MATCH, WRAP, 0, 7, 0, 0);
    }

    private void renderPicker(LinearLayout parent) {
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = tv("\u2190  Back", 14, Ui.ACCENT, true);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(8), 0, dp(12), 0);
        back.setBackground(Ui.ripple(Ui.rounded(14, Color.TRANSPARENT, 0, 0), 0x22FFFFFF));
        back.setOnClickListener(v -> closePicker());
        top.addView(back, new LinearLayout.LayoutParams(WRAP, dp(44)));
        parent.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        add(parent, tv("Add teams", 22, Ui.TEXT, true), MATCH, WRAP, 0, 6, 0, 0);
        TextView intro = tv("Pick the teams you follow. Tap Add to add a team. Their games then show under Upcoming games.",
                13, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 4, 0, 0);

        LinearLayout filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(activity);
        input.setHint("Find a team");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setSelectAllOnFocus(false);
        input.setText(pickerFilter);
        input.setBackground(Ui.rounded(15, Ui.SURFACE_2, 1, Ui.OUTLINE));
        input.setPadding(dp(14), 0, dp(10), 0);
        input.setContentDescription("Find a team by name");
        input.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || enter) {
                pickerFilter = input.getText().toString().trim();
                hideKeyboard(input);
                render(true);
                return true;
            }
            return false;
        });
        filterRow.addView(input, new LinearLayout.LayoutParams(0, dp(46), 1f));
        TextView find = tv("Find", 13, Ui.ON_ACCENT, true);
        find.setGravity(Gravity.CENTER);
        find.setPadding(dp(14), 0, dp(14), 0);
        find.setBackground(Ui.ripple(Ui.rounded(14, Ui.ACCENT, 0, 0), 0x33000000));
        find.setOnClickListener(v -> {
            pickerFilter = input.getText().toString().trim();
            hideKeyboard(input);
            render(true);
        });
        LinearLayout.LayoutParams findParams = new LinearLayout.LayoutParams(WRAP, dp(46));
        findParams.leftMargin = dp(8);
        filterRow.addView(find, findParams);
        add(parent, filterRow, MATCH, WRAP, 0, 12, 0, 0);

        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout chips = new LinearLayout(activity);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(12), 0, dp(2));
        addLeagueChip(scroller, chips, "All", "");
        for (SportsClient.League league : SportsClient.LEAGUES) {
            addLeagueChip(scroller, chips, league.label, league.label);
        }
        scroller.addView(chips, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (teamsLoading && allTeams == null) {
            add(parent, tv("Loading teams\u2026", 13, Ui.MUTED, false), MATCH, WRAP, 0, 12, 0, 0);
            return;
        }
        if (!teamsError.isEmpty() && allTeams == null) {
            add(parent, messageCard("Couldn't load teams", teamsError, "Try again",
                    () -> loadAllTeams()), MATCH, WRAP, 0, 12, 0, 0);
            return;
        }
        if (allTeams == null) {
            add(parent, tv("Loading teams\u2026", 13, Ui.MUTED, false), MATCH, WRAP, 0, 12, 0, 0);
            if (!teamsLoading) {
                loadAllTeams();
            }
            return;
        }

        String filter = pickerFilter.toLowerCase(Locale.US);
        List<SportsClient.Team> shown = new ArrayList<>();
        for (SportsClient.Team team : allTeams) {
            if (!pickerLeague.isEmpty() && !pickerLeague.equals(team.leagueLabel)) {
                continue;
            }
            if (!filter.isEmpty()) {
                String haystack = (team.name + " " + team.abbreviation).toLowerCase(Locale.US);
                if (!haystack.contains(filter)) {
                    continue;
                }
            }
            shown.add(team);
        }
        int total = shown.size();
        if (shown.size() > PICKER_LIMIT) {
            shown = new ArrayList<>(shown.subList(0, PICKER_LIMIT));
        }
        TextView count = tv(total == 0 ? "No teams match."
                        : "Showing " + shown.size() + (total > shown.size() ? " of " + total : "")
                        + (total > shown.size() ? " teams. Type a name to find more." : " teams."),
                11.5f, Ui.DIM, false);
        add(parent, count, MATCH, WRAP, 2, 12, 0, 2);

        for (SportsClient.Team team : shown) {
            add(parent, buildPickerTeamRow(team), MATCH, WRAP, 0, 7, 0, 0);
        }
    }

    private void addLeagueChip(final HorizontalScrollView scroller, LinearLayout row,
                               String label, final String value) {
        final boolean selected = pickerLeague.equals(value);
        addSelectableChip(scroller, row, label, selected, () -> {
            if (!pickerLeague.equals(value)) {
                pickerLeague = value;
                render(true);
            }
        });
    }

    private LinearLayout buildPickerTeamRow(final SportsClient.Team team) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.rounded(15, Ui.SURFACE, 1, Ui.OUTLINE));
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        FrameLayout logoBox = new FrameLayout(activity);
        logoBox.setBackground(Ui.rounded(12, Ui.SURFACE_2, 0, 0));
        if (team.logo != null && !team.logo.isEmpty()) {
            ImageView logo = new ImageView(activity);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(3), dp(3), dp(3), dp(3));
            logoBox.addView(logo, new FrameLayout.LayoutParams(MATCH, MATCH));
            images.load(team.logo, logo);
        } else {
            TextView mono = tv(initials(team.name), 9.5f, Ui.MUTED, true);
            mono.setGravity(Gravity.CENTER);
            logoBox.addView(mono, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        row.addView(logoBox, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(10);
        row.addView(column, columnParams);

        TextView name = tv(team.name, 14, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        add(column, tv(team.leagueLabel, 11, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

        final boolean favorite = Favorites.isTeamFavorite(prefs, team);
        TextView toggle = tv(favorite ? "\u2713 Added" : "Add", 12, favorite ? Ui.ON_ACCENT : Ui.TEXT, true);
        toggle.setGravity(Gravity.CENTER);
        toggle.setPadding(dp(11), 0, dp(11), 0);
        toggle.setBackground(favorite
                ? Ui.ripple(Ui.rounded(12, Ui.ACCENT, 0, 0), 0x33000000)
                : Ui.ripple(Ui.rounded(12, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x22FFFFFF));
        toggle.setOnClickListener(v -> {
            Favorites.toggleTeam(prefs, team);
            teamsChangedInPicker = true;
            gamesStale = true;
            reloadFavorites();
            render(true);
        });
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        toggleParams.leftMargin = dp(8);
        row.addView(toggle, toggleParams);
        return row;
    }

    // ---------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------

    private void openPicker() {
        favView = VIEW_TEAMS;
        pickerOpen = true;
        pickerLeague = "";
        pickerFilter = "";
        teamsChangedInPicker = false;
        render();
        if (allTeams == null && !teamsLoading) {
            loadAllTeams();
        }
    }

    private void closePicker() {
        if (!pickerOpen) {
            return;
        }
        pickerOpen = false;
        favView = VIEW_TEAMS;
        reloadFavorites();
        if (teamsChangedInPicker) {
            teamsChangedInPicker = false;
            gamesStale = true;
            games.clear();
            gamesError = "";
        }
        render();
    }

    private void removeTeam(Favorites.Team team) {
        Favorites.removeTeam(prefs, team);
        reloadFavorites();
        gamesStale = true;
        games.clear();
        gamesError = "";
        render(true);
    }

    private void toggleFavoriteTitle(JustWatchClient.Title title) {
        boolean added = Favorites.toggleTitle(prefs, title);
        reloadFavorites();
        if (added) {
            loadAvailability();
        } else {
            pruneAvailability();
        }
        render(true);
    }

    private void removeFavoriteTitle(Favorites.Title fav) {
        Favorites.removeTitle(prefs, fav);
        reloadFavorites();
        pruneAvailability();
        render(true);
    }

    private void openFavorite(Favorites.Title fav) {
        if (listener == null) {
            return;
        }
        JustWatchClient.Title match = availability.get(fav.key());
        if (match == null) {
            match = fav.toTitle();
        }
        listener.openTitle(match);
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

    // ---------------------------------------------------------------------
    // Small UI helpers
    // ---------------------------------------------------------------------

    private FrameLayout posterBox(String url, String title, int width, int height) {
        FrameLayout box = new FrameLayout(activity);
        final int[] colors = {
                0xFF23395B, 0xFF3A2E5C, 0xFF1F4A4A, 0xFF5A2E3D, 0xFF2F4858, 0xFF4B3F2A
        };
        int color = colors[(title == null ? 0 : (title.hashCode() & 0x7fffffff)) % colors.length];
        box.setBackground(Ui.rounded(11, color, 0, 0));
        box.setClipToOutline(true);

        TextView placeholder = tv(initials(title), 17, 0x99FFFFFF, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));

        if (url != null && !url.isEmpty()) {
            ImageView image = new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(image, new FrameLayout.LayoutParams(MATCH, MATCH));
            images.load(url, image);
        }
        return box;
    }

    private static String metaText(JustWatchClient.Title title) {
        StringBuilder builder = new StringBuilder();
        if (title.year > 0) {
            builder.append(title.year).append(" \u00B7 ");
        }
        builder.append(title.isShow() ? "TV show" : "Movie");
        return builder.toString();
    }

    private static int categoryColor(int rank) {
        switch (rank) {
            case JustWatchClient.CAT_FREE:
                return Ui.GREEN;
            case JustWatchClient.CAT_SUB:
                return Ui.BLUE;
            case JustWatchClient.CAT_RENT:
                return Ui.ACCENT;
            case JustWatchClient.CAT_BUY:
            default:
                return Ui.PURPLE;
        }
    }

    private static String stateText(SportsClient.Event event) {
        if (event.isLive()) {
            return "LIVE";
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

    private TextView heading(String text) {
        TextView view = tv(text, 11.5f, Ui.ACCENT, true);
        view.setLetterSpacing(0.12f);
        return view;
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(16, Ui.SURFACE, 1, Ui.OUTLINE));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private LinearLayout messageCard(String titleText, String bodyText, String actionLabel,
                                     final Runnable action) {
        LinearLayout card = cardBox();
        card.addView(tv(titleText, 15.5f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(bodyText, 12.5f, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        if (actionLabel != null && action != null) {
            TextView button = pillButton(actionLabel, true);
            button.setOnClickListener(v -> action.run());
            add(card, button, WRAP, dp(40), 0, 12, 0, 0);
        }
        return card;
    }

    private TextView pillButton(String label, boolean primary) {
        TextView button = tv(label, 12.5f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setBackground(primary
                ? Ui.ripple(Ui.rounded(12, Ui.ACCENT, 0, 0), 0x33000000)
                : Ui.ripple(Ui.rounded(12, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x22FFFFFF));
        return button;
    }

    private void hideKeyboard(View view) {
        if (view == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
        view.clearFocus();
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
