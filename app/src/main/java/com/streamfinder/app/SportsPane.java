package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Handler;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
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
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** Sports tab: live scores, upcoming games, and official watch links from ESPN data. */
final class SportsPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MENU_NONE = 0;
    private static final int MENU_LEAGUE = 1;
    private static final int MENU_TEAM = 2;

    private final Activity activity;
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

    private static final class Choice {
        final String label;
        final boolean selected;
        final Runnable action;

        Choice(String label, boolean selected, Runnable action) {
            this.label = label;
            this.selected = selected;
            this.action = action;
        }
    }

    SportsPane(Activity activity, ExecutorService pool, Handler main) {
        this.activity = activity;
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
        refreshButton.setOnClickListener(v -> load());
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

        TextView intro = tv("Live games and upcoming matchups from ESPN. Use League or Team to narrow the list. Watch buttons open the official app or website.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        content.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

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
        TextView leagueButton = menuButton("League", leagueValue, openMenu == MENU_LEAGUE);
        leagueButton.setContentDescription("League menu. Current choice: " + leagueValue);
        leagueButton.setOnClickListener(v -> toggleMenu(MENU_LEAGUE));
        buttons.addView(leagueButton, new LinearLayout.LayoutParams(0, dp(54), 1f));

        String teamValue = selectedTeamId.isEmpty() ? "All teams" : selectedTeamName;
        TextView teamButton = menuButton("Team", teamValue, openMenu == MENU_TEAM);
        teamButton.setContentDescription("Team menu. Current choice: " + teamValue);
        teamButton.setOnClickListener(v -> toggleMenu(MENU_TEAM));
        LinearLayout.LayoutParams teamParams = new LinearLayout.LayoutParams(0, dp(54), 1f);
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

    /** Two-line classic button: small caption and caret above the current choice. */
    private TextView menuButton(String caption, String value, boolean open) {
        SpannableStringBuilder label = new SpannableStringBuilder();
        label.append(caption).append(open ? "  \u25B4\n" : "  \u25BE\n");
        label.setSpan(new RelativeSizeSpan(0.78f), 0, label.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.append(value);
        TextView button = Ui.button(activity, label, 12,
                open ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        button.setSingleLine(false);
        button.setMaxLines(2);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setMinHeight(dp(54));
        button.setPadding(dp(8), dp(4), dp(8), dp(4));
        button.setLineSpacing(0, 1.05f);
        return button;
    }

    private LinearLayout.LayoutParams panelParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(8);
        return params;
    }

    private View buildLeaguePanel() {
        LinearLayout panel = panelBox();
        panel.addView(sectionLabel("CHOOSE A LEAGUE"), new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView all = Ui.button(activity, "All leagues", 12,
                selectedLeague.isEmpty() ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        all.setContentDescription("All leagues" + (selectedLeague.isEmpty() ? ", selected" : ""));
        all.setOnClickListener(v -> chooseLeague(""));
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(MATCH, dp(42));
        allParams.topMargin = dp(8);
        panel.addView(all, allParams);

        List<Choice> national = new ArrayList<>();
        List<Choice> soccer = new ArrayList<>();
        for (final SportsClient.League league : SportsClient.LEAGUES) {
            Choice choice = new Choice(league.label, selectedLeague.equals(league.label),
                    () -> chooseLeague(league.label));
            if (league.path.startsWith("soccer/")) {
                soccer.add(choice);
            } else {
                national.add(choice);
            }
        }
        addGroupLabel(panel, "TEAMS AND GAMES");
        addGrid(panel, national);
        addGroupLabel(panel, "SOCCER LEAGUES");
        addGrid(panel, soccer);
        return panel;
    }

    private View buildTeamPanel() {
        LinearLayout panel = panelBox();
        if (selectedLeague.isEmpty()) {
            panel.addView(sectionLabel("CHOOSE A LEAGUE FIRST"), new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView note = tv("Pick a league. Then pick a team from that league.",
                    12.5f, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(panel, note, MATCH, WRAP, 0, 4, 0, 0);

            List<Choice> national = new ArrayList<>();
            List<Choice> soccer = new ArrayList<>();
            for (final SportsClient.League league : SportsClient.LEAGUES) {
                Choice choice = new Choice(league.label, false, () -> {
                    selectedLeague = league.label;
                    selectedTeamId = "";
                    selectedTeamName = "";
                    SportsClient.League found = leagueForLabel(league.label);
                    if (found != null) {
                        loadTeams(found);
                    }
                    render(true);
                });
                if (league.path.startsWith("soccer/")) {
                    soccer.add(choice);
                } else {
                    national.add(choice);
                }
            }
            addGroupLabel(panel, "TEAMS AND GAMES");
            addGrid(panel, national);
            addGroupLabel(panel, "SOCCER LEAGUES");
            addGrid(panel, soccer);
            return panel;
        }

        final SportsClient.League league = leagueForLabel(selectedLeague);
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = sectionLabel("TEAMS  \u00B7  " + selectedLeague);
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

    private LinearLayout panelBox() {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.rounded(10, Ui.SURFACE, 1, Ui.OUTLINE));
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        return panel;
    }

    private TextView sectionLabel(String text) {
        TextView view = tv(text, 10.5f, Ui.ACCENT, true);
        view.setLetterSpacing(0.12f);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private void addGroupLabel(LinearLayout panel, String text) {
        TextView label = tv(text, 10, Ui.DIM, true);
        label.setLetterSpacing(0.12f);
        add(panel, label, MATCH, WRAP, 0, 14, 0, 0);
    }

    private void addGrid(LinearLayout panel, List<Choice> choices) {
        final int columns = 2;
        LinearLayout row = null;
        for (int i = 0; i < choices.size(); i++) {
            int column = i % columns;
            if (column == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
                rowParams.topMargin = dp(6);
                panel.addView(row, rowParams);
            }
            final Choice choice = choices.get(i);
            TextView button = Ui.button(activity, choice.label, 11, choice.selected
                    ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            button.setPadding(dp(6), 0, dp(6), 0);
            button.setContentDescription(choice.label + (choice.selected ? ", selected" : ""));
            button.setOnClickListener(v -> choice.action.run());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1f);
            if (column != 0) {
                params.leftMargin = dp(6);
            }
            row.addView(button, params);
        }
        if (row != null) {
            int remainder = choices.size() % columns;
            for (int i = remainder; i != 0 && i < columns; i++) {
                View spacer = new View(activity);
                LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerParams.leftMargin = dp(6);
                row.addView(spacer, spacerParams);
            }
        }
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

        card.addView(buildTeamRow(event, true), teamRowParams(10));
        card.addView(buildTeamRow(event, false), teamRowParams(5));

        String broadcastLine = event.broadcasts.isEmpty()
                ? "TV listing not available"
                : TextUtils.join(" \u00B7 ", event.broadcasts);
        TextView broadcastView = tv(broadcastLine, 11, event.broadcasts.isEmpty() ? Ui.DIM : Ui.MUTED, false);
        broadcastView.setSingleLine(true);
        broadcastView.setEllipsize(TextUtils.TruncateAt.END);
        add(card, broadcastView, MATCH, WRAP, 0, 11, 0, 0);

        if (!event.watchServices.isEmpty()) {
            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            int count = Math.min(2, event.watchServices.size());
            for (int i = 0; i < count; i++) {
                final ServiceCatalog.Service service = event.watchServices.get(i);
                boolean primary = i == 0;
                TextView button = Ui.button(activity, "Open " + service.name, 11.5f,
                        primary ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
                button.setOnClickListener(v -> openService(service));
                LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(0, dp(40), 1f);
                if (i > 0) {
                    buttonParams.leftMargin = dp(8);
                }
                actions.addView(button, buttonParams);
            }
            add(card, actions, MATCH, WRAP, 0, 9, 0, 0);
        }
        return card;
    }

    private LinearLayout.LayoutParams teamRowParams(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(topDp);
        return params;
    }

    private LinearLayout buildTeamRow(final SportsClient.Event event, boolean home) {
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
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        nameParams.leftMargin = dp(10);
        row.addView(nameView, nameParams);

        TextView valueView;
        if (event.isLive() || event.isFinal()) {
            valueView = tv(score.isEmpty() ? "\u2013" : score, 15.5f, loser ? Ui.MUTED : Ui.TEXT, true);
        } else {
            valueView = tv(record, 11.5f, Ui.MUTED, false);
        }
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        valueParams.leftMargin = dp(10);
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
