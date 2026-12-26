package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Favorites tab: teams, favorite movies and shows, and theaters. Suggestions
 * based on the favorite titles are on the For you tab. The Watch list is in
 * Search. Upcoming games for the picked teams are on the Sports tab under My teams.
 */
final class FavoritesPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PICKER_LIMIT = 60;
    private static final int CINEMA_PER_THEATER = 8;
    private static final int VIEW_TEAMS = 0;
    private static final int VIEW_TITLES = 1;
    private static final int VIEW_THEATERS = 2;
    private static final int VIEW_HISTORY = 3;

    interface Listener {
        void openTitle(JustWatchClient.Title title);

        /** Opens a Plex movie or episode saved in the watched history. */
        void openPlex(History.Entry entry);

        /** Loads the Plex image for a watched history row. */
        void loadPlexImage(History.Entry entry, ImageView target);
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final ExecutorService pool;
    private final Handler main;
    private final Listener listener;
    private final ImageLoader images = ImageLoader.get();

    private final FrameLayout root;
    private final LinearLayout mainLayout;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final FrameLayout pickerHost;
    private ScrollView pickerScroll;

    private String country;
    private String language;
    private String regionPhrase;

    private final List<Favorites.Team> favTeams = new ArrayList<>();
    private final List<Favorites.Title> favoriteTitles = new ArrayList<>();
    private final List<Favorites.Theater> favTheaters = new ArrayList<>();
    private final List<History.Entry> historyEntries = new ArrayList<>();

    private boolean loaded = false;
    private boolean favoritesDirty = false;
    private boolean regionDirty = false;
    private int favView = VIEW_TEAMS;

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
    private boolean pickerLeagueMenuOpen = false;
    private String pickerFilter = "";

    // Movies now playing at favorite theaters, from JustWatch cinema listings.
    private List<JustWatchClient.Title> cinemaTitles = null;
    private String cinemaTitlesCountry = "";
    private String cinemaRequestedCountry = "";
    private boolean cinemaLoading = false;
    private String cinemaError = "";
    private int cinemaSeq = 0;

    FavoritesPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main,
                  String country, String language, String regionPhrase, Listener listener,
                  final Runnable onAbout) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;
        this.country = country;
        this.language = language;
        this.regionPhrase = regionPhrase;
        this.listener = listener;

        root = new FrameLayout(activity);
        root.setBackgroundColor(Ui.BG);

        mainLayout = new LinearLayout(activity);
        mainLayout.setOrientation(LinearLayout.VERTICAL);
        mainLayout.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        header.addView(Ui.headerTitle(activity, "Favorites"), new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refresh = Ui.button(activity, "Refresh", 12, Ui.BTN_SECONDARY);
        refresh.setContentDescription("Refresh favorites");
        refresh.setOnClickListener(v -> refreshAll());
        header.addView(refresh, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView about = Ui.infoButton(activity, v -> onAbout.run());
        LinearLayout.LayoutParams aboutParams = new LinearLayout.LayoutParams(dp(Ui.BTN_HEIGHT), dp(Ui.BTN_HEIGHT));
        aboutParams.leftMargin = dp(8);
        header.addView(about, aboutParams);
        mainLayout.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(28));
        scroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        mainLayout.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        root.addView(mainLayout, new FrameLayout.LayoutParams(MATCH, MATCH));

        pickerHost = new FrameLayout(activity);
        pickerHost.setBackgroundColor(Ui.BG);
        pickerHost.setClickable(true);
        pickerHost.setVisibility(View.GONE);
        root.addView(pickerHost, new FrameLayout.LayoutParams(MATCH, MATCH));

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
            render();
        } else if (regionDirty) {
            regionDirty = false;
            render(true);
        } else {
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
        addSeq++;
        cinemaSeq++;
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
        if (favView == VIEW_THEATERS && !favTheaters.isEmpty()) {
            startCinemaLoad();
        }
        render(true);
    }

    // ---------------------------------------------------------------------
    // Data loading
    // ---------------------------------------------------------------------

    private void reloadFavorites() {
        favTeams.clear();
        favTeams.addAll(Favorites.loadTeams(prefs));
        favoriteTitles.clear();
        favoriteTitles.addAll(Favorites.loadFavoriteTitles(prefs));
        favTheaters.clear();
        favTheaters.addAll(Favorites.loadTheaters(prefs));
        historyEntries.clear();
        historyEntries.addAll(History.load(prefs));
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

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        render(false);
    }

    private void render(boolean keepScroll) {
        if (pickerOpen) {
            final int oldPickerY = pickerScroll != null ? pickerScroll.getScrollY() : 0;
            final boolean keepPicker = keepScroll;
            renderPickerOverlay();
            if (pickerScroll != null) {
                pickerScroll.post(() -> pickerScroll.scrollTo(0, keepPicker ? oldPickerY : 0));
            }
            return;
        }
        mainLayout.setVisibility(View.VISIBLE);
        pickerHost.setVisibility(View.GONE);
        pickerHost.removeAllViews();
        pickerScroll = null;
        final int oldScrollY = scroll.getScrollY();
        content.removeAllViews();
        renderMain(content);
        TextView footer = tv("Schedules come from ESPN and TV listings from LiveSoccerTV. Availability data comes from JustWatch. Some links may be affiliate links.",
                11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(0, 1.18f);
        add(content, footer, MATCH, WRAP, 0, 22, 0, 0);
        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    private void renderMain(LinearLayout parent) {
        renderTopFilters(parent);
        if (favView == VIEW_TEAMS) {
            renderTeamsView(parent);
        } else if (favView == VIEW_THEATERS) {
            renderTheatersView(parent);
        } else if (favView == VIEW_HISTORY) {
            renderHistoryView(parent);
        } else {
            renderTitlesView(parent);
        }
    }

    /** Team picker as a full-screen view, with the same top bar as the detail screens. */
    private void renderPickerOverlay() {
        pickerHost.removeAllViews();
        pickerHost.setVisibility(View.VISIBLE);
        mainLayout.setVisibility(View.INVISIBLE);

        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(Ui.BG);

        LinearLayout topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(6), dp(18), dp(4));

        TextView back = Ui.button(activity, "\u2190  Back", 12, Ui.BTN_SECONDARY);
        back.setContentDescription("Back to favorites");
        back.setOnClickListener(v -> closePicker());
        topBar.addView(back, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        wrapper.addView(topBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        pickerScroll = new ScrollView(activity);
        pickerScroll.setFillViewport(true);
        pickerScroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), dp(28));
        pickerScroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));
        wrapper.addView(pickerScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        pickerHost.addView(wrapper, new FrameLayout.LayoutParams(MATCH, MATCH));
        renderPicker(body);
    }

    private void renderTopFilters(LinearLayout parent) {
        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(4));
        addSelectableChip(scroller, row, "Teams", favView == VIEW_TEAMS,
                () -> setFavView(VIEW_TEAMS));
        addSelectableChip(scroller, row, "Movies & shows", favView == VIEW_TITLES,
                () -> setFavView(VIEW_TITLES));
        addSelectableChip(scroller, row, "Theaters", favView == VIEW_THEATERS,
                () -> setFavView(VIEW_THEATERS));
        addSelectableChip(scroller, row, "History", favView == VIEW_HISTORY,
                () -> setFavView(VIEW_HISTORY));
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void setFavView(int view) {
        if (pickerOpen) {
            pickerOpen = false;
            reloadFavorites();
        }
        if (favView == view) {
            return;
        }
        favView = view;
        render();
    }

    private void renderTeamsView(LinearLayout parent) {
        TextView intro = tv("Your teams and their upcoming games show in Sports under My teams. Use Add teams below to pick teams from every league, including soccer.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        if (favTeams.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite teams yet", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Pick the teams you follow. Their next games then show in Sports under My teams.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            TextView add = pillButton("Add teams", true);
            add.setOnClickListener(v -> openPicker());
            add(card, add, MATCH, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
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
            logoBox.setBackground(Ui.rounded(Ui.R_CONTROL, Ui.SURFACE_2, 0, 0));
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
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(name, 8f);
            column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
            add(column, tv(team.leagueLabel, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

            TextView remove = Ui.button(activity, "Remove", 10, Ui.BTN_SECONDARY);
            remove.setOnClickListener(v -> removeTeam(team));
            rowView.addView(remove, new LinearLayout.LayoutParams(WRAP, dp(34)));
            card.addView(rowView, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        TextView add = pillButton("Add teams", true);
        add.setOnClickListener(v -> openPicker());
        add(card, add, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 4);
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
    }

    private TextView addSelectableChip(final HorizontalScrollView scroller, LinearLayout row,
                                       String label, boolean selected, final Runnable onClick) {
        TextView chip = Ui.button(activity, label, 12,
                selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> onClick.run());
        if (selected) {
            chip.post(() -> scroller.scrollTo(Math.max(0, chip.getLeft() - dp(16)), 0));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        params.rightMargin = dp(8);
        row.addView(chip, params);
        return chip;
    }

    private void renderTheatersView(LinearLayout parent) {
        TextView intro = tv("Pick the theaters you go to. Their showtimes show first on a movie page. Local theaters open their own showtimes page from each movie.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        if (favTheaters.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No favorite theaters yet", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Add a theater below, or add your own at the bottom. When a movie has showtimes there, that theater shows first with a Favorite theater label.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
        } else {
            LinearLayout card = cardBox();
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            for (final Favorites.Theater theater : favTheaters) {
                LinearLayout rowView = new LinearLayout(activity);
                rowView.setOrientation(LinearLayout.HORIZONTAL);
                rowView.setGravity(Gravity.CENTER_VERTICAL);
                rowView.setPadding(0, dp(6), 0, dp(6));
                LinearLayout textColumn = new LinearLayout(activity);
                textColumn.setOrientation(LinearLayout.VERTICAL);
                TextView name = tv(theater.name, 14.5f, Ui.TEXT, true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                Ui.fit(name, 8f);
                textColumn.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
                if (!theater.url.isEmpty()) {
                    textColumn.addView(tv("Local theater \u00B7 opens its showtimes page", 11.5f, Ui.MUTED, false),
                            new LinearLayout.LayoutParams(MATCH, WRAP));
                }
                rowView.addView(textColumn, new LinearLayout.LayoutParams(0, WRAP, 1f));
                TextView remove = Ui.button(activity, "Remove", 10, Ui.BTN_SECONDARY);
                remove.setContentDescription("Remove " + theater.name + " from favorite theaters");
                remove.setOnClickListener(v -> {
                    Favorites.toggleTheater(prefs, theater.name, theater.url);
                    reloadFavorites();
                    render(true);
                });
                LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(WRAP, dp(34));
                removeParams.leftMargin = dp(8);
                rowView.addView(remove, removeParams);
                card.addView(rowView, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
        }

        if (!favTheaters.isEmpty()) {
            renderNowPlaying(parent);
        }

        add(parent, heading("ADD A THEATER"), MATCH, WRAP, 0, 18, 0, 0);
        LinearLayout list = cardBox();
        list.setPadding(dp(12), dp(8), dp(12), dp(8));
        int remaining = 0;
        for (final String theater : ServiceCatalog.THEATERS) {
            if (isFavoriteTheater(theater)) {
                continue;
            }
            remaining++;
            final String showtimesUrl = ServiceCatalog.theaterUrl(theater);
            LinearLayout rowView = new LinearLayout(activity);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setPadding(0, dp(6), 0, dp(6));
            LinearLayout textColumn = new LinearLayout(activity);
            textColumn.setOrientation(LinearLayout.VERTICAL);
            TextView name = tv(theater, 14.5f, Ui.TEXT, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(name, 8f);
            textColumn.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
            if (!showtimesUrl.isEmpty()) {
                textColumn.addView(tv("Local theater \u00B7 opens its showtimes page", 11.5f, Ui.MUTED, false),
                        new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            rowView.addView(textColumn, new LinearLayout.LayoutParams(0, WRAP, 1f));
            TextView addButton = Ui.button(activity, "Add", 10, Ui.BTN_PRIMARY);
            addButton.setContentDescription("Add " + theater + " as a favorite theater");
            addButton.setOnClickListener(v -> {
                Favorites.toggleTheater(prefs, theater, showtimesUrl);
                reloadFavorites();
                render(true);
            });
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(WRAP, dp(34));
            buttonParams.leftMargin = dp(8);
            rowView.addView(addButton, buttonParams);
            list.addView(rowView, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        if (remaining == 0) {
            list.addView(tv("All listed theaters are in your favorites.", 13, Ui.MUTED, false),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        add(parent, list, MATCH, WRAP, 0, 8, 0, 0);

        add(parent, heading("ADD YOUR OWN THEATER"), MATCH, WRAP, 0, 18, 0, 0);
        TextView customIntro = tv("For a small local theater that is not in the list. Enter its name and its showtimes web page. A Showtimes button then shows on movie pages.",
                12.5f, Ui.MUTED, false);
        customIntro.setLineSpacing(0, 1.15f);
        add(parent, customIntro, MATCH, WRAP, 0, 6, 0, 0);

        LinearLayout customCard = cardBox();
        final EditText theaterNameInput = new EditText(activity);
        theaterNameInput.setHint("Theater name");
        theaterNameInput.setHintTextColor(Ui.DIM);
        theaterNameInput.setTextColor(Ui.TEXT);
        theaterNameInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        theaterNameInput.setSingleLine(true);
        theaterNameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        theaterNameInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        theaterNameInput.setBackground(Ui.field());
        theaterNameInput.setPadding(dp(14), 0, dp(10), 0);
        theaterNameInput.setContentDescription("Local theater name");
        add(customCard, theaterNameInput, MATCH, dp(48), 0, 0, 0, 0);

        final EditText theaterUrlInput = new EditText(activity);
        theaterUrlInput.setHint("Showtimes link (for example bigrapidsmovies.com/movies)");
        theaterUrlInput.setHintTextColor(Ui.DIM);
        theaterUrlInput.setTextColor(Ui.TEXT);
        theaterUrlInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        theaterUrlInput.setSingleLine(true);
        theaterUrlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        theaterUrlInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        theaterUrlInput.setBackground(Ui.field());
        theaterUrlInput.setPadding(dp(14), 0, dp(10), 0);
        theaterUrlInput.setContentDescription("Local theater showtimes link");
        add(customCard, theaterUrlInput, MATCH, dp(48), 0, 8, 0, 0);

        TextView addCustom = pillButton("Add theater", true);
        addCustom.setOnClickListener(v -> {
            String name = theaterNameInput.getText().toString().trim();
            String url = normalizeTheaterUrl(theaterUrlInput.getText().toString());
            if (name.isEmpty() || url.isEmpty()) {
                Toast.makeText(activity, "Enter a theater name and showtimes link.", Toast.LENGTH_SHORT).show();
                return;
            }
            Favorites.toggleTheater(prefs, name, url);
            hideKeyboard(theaterNameInput);
            reloadFavorites();
            render();
        });
        add(customCard, addCustom, MATCH, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
        add(parent, customCard, MATCH, WRAP, 0, 8, 0, 0);

        TextView credit = tv("Theater names come from JustWatch listings. Favorite theaters stay on this phone.",
                11, Ui.DIM, false);
        credit.setLineSpacing(0, 1.18f);
        add(parent, credit, MATCH, WRAP, 0, 14, 0, 0);
    }

    // ---------------------------------------------------------------------
    // Now playing at the favorite theaters
    // ---------------------------------------------------------------------

    /** Movies at the favorite theaters, from JustWatch cinema listings for the region. */
    private void renderNowPlaying(LinearLayout parent) {
        ensureCinemaLoaded();
        add(parent, heading("NOW PLAYING AT YOUR THEATERS"), MATCH, WRAP, 0, 18, 0, 0);
        TextView note = tv("Movies with showtimes in " + regionPhrase
                        + ". Tap a movie for details and tickets.",
                12.5f, Ui.MUTED, false);
        note.setLineSpacing(0, 1.15f);
        add(parent, note, MATCH, WRAP, 0, 6, 0, 0);

        if (!cinemaError.isEmpty()) {
            add(parent, messageCard("Couldn't load showtimes", cinemaError, "Try again",
                    () -> {
                        startCinemaLoad();
                        render(true);
                    }), MATCH, WRAP, 0, 10, 0, 0);
        }
        if (cinemaLoading && (cinemaTitles == null || !cinemaTitlesCountry.equals(country))) {
            add(parent, tv("Loading movies in theaters\u2026", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        if (cinemaTitles == null) {
            return;
        }
        if (cinemaTitles.isEmpty()) {
            add(parent, tv("No movies in theaters in " + regionPhrase + " right now.",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 10, 0, 0);
            return;
        }
        for (final Favorites.Theater theater : favTheaters) {
            add(parent, buildTheaterNowCard(theater), MATCH, WRAP, 0, 10, 0, 0);
        }
        TextView credit = tv("Showtimes come from JustWatch listings. A ticket seller such as Fandango or Atom Tickets "
                        + "shows the movies for the theaters it lists.",
                11, Ui.DIM, false);
        credit.setLineSpacing(0, 1.18f);
        add(parent, credit, MATCH, WRAP, 0, 10, 0, 0);
    }

    private LinearLayout buildTheaterNowCard(final Favorites.Theater theater) {
        LinearLayout card = cardBox();
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView name = tv(theater.name, 14.5f, Ui.TEXT, true);
        int nameHeight = Ui.fitLines(name, 14.5f, 2, 8f);
        card.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));

        List<JustWatchClient.Title> playing = cinemaFor(theater);
        if (playing.isEmpty()) {
            TextView none = tv("No showtime listings for " + theater.name + " right now.",
                    12.5f, Ui.MUTED, false);
            none.setLineSpacing(0, 1.15f);
            add(card, none, MATCH, WRAP, 0, 4, 0, 0);
            if (!theater.url.isEmpty()) {
                TextView open = pillButton("Open showtimes", false);
                open.setContentDescription("Open the " + theater.name + " showtimes page");
                open.setOnClickListener(v -> {
                    Toast.makeText(activity, "Opening " + theater.name + " showtimes.", Toast.LENGTH_SHORT).show();
                    openWeb(theater.url, "Could not open " + theater.name + ".");
                });
                add(card, open, MATCH, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
            }
            return card;
        }
        int shown = Math.min(playing.size(), CINEMA_PER_THEATER);
        for (int i = 0; i < shown; i++) {
            add(card, buildCinemaMovieRow(playing.get(i)), MATCH, WRAP, 0, i == 0 ? 8 : 0, 0, 0);
        }
        if (playing.size() > shown) {
            add(card, tv("And " + (playing.size() - shown) + " more at " + theater.name + ".",
                    11.5f, Ui.DIM, false), MATCH, WRAP, 0, 8, 0, 0);
        }
        return card;
    }

    /** Movies in the listings with a cinema offer that matches this favorite theater. */
    private List<JustWatchClient.Title> cinemaFor(Favorites.Theater theater) {
        List<JustWatchClient.Title> out = new ArrayList<>();
        if (theater == null || cinemaTitles == null) {
            return out;
        }
        String wanted = ServiceCatalog.theaterKey("", theater.name);
        if (wanted.isEmpty()) {
            return out;
        }
        for (JustWatchClient.Title title : cinemaTitles) {
            if (title == null || title.offers == null || title.isShow()) {
                continue;
            }
            for (JustWatchClient.Offer offer : title.offers) {
                if (offer == null || !offer.isInTheaters()) {
                    continue;
                }
                if (ServiceCatalog.theaterKey(offer.tech, offer.service).equals(wanted)) {
                    out.add(title);
                    break;
                }
            }
        }
        return out;
    }

    private LinearLayout buildCinemaMovieRow(final JustWatchClient.Title title) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, 0x00000000, 0, 0), 0x33FFFFFF));
        row.setPadding(dp(4), dp(8), dp(4), dp(8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(title.title + (title.year > 0 ? ", " + title.year : "")
                + ", opens details and showtimes");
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
        int nameHeight = Ui.fitLines(name, 14, 2, 8f);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));

        String meta = title.year > 0 ? title.year + " \u00B7 In theaters" : "In theaters";
        add(column, tv(meta, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        TextView more = tv("Details  \u203A", 12, Ui.ACCENT, true);
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        moreParams.leftMargin = dp(8);
        row.addView(more, moreParams);
        return row;
    }

    /** Starts the first load for the region when the Theaters view needs it. Does not render. */
    private void ensureCinemaLoaded() {
        if (favTheaters.isEmpty() || cinemaLoading) {
            return;
        }
        if (cinemaTitles != null && cinemaTitlesCountry.equals(country)) {
            return;
        }
        if (cinemaRequestedCountry.equals(country)) {
            return;
        }
        startCinemaLoad();
    }

    /** Loads JustWatch cinema listings for the region on the shared pool. */
    private void startCinemaLoad() {
        cinemaSeq++;
        final int mySeq = cinemaSeq;
        final String usedCountry = country;
        final String usedLanguage = language;
        cinemaRequestedCountry = usedCountry;
        cinemaLoading = true;
        cinemaError = "";
        try {
            pool.execute(() -> {
                List<JustWatchClient.Title> found = null;
                boolean failed = false;
                try {
                    found = JustWatchClient.inTheaters(usedCountry, usedLanguage);
                } catch (Exception e) {
                    failed = true;
                }
                final List<JustWatchClient.Title> result = found;
                final boolean error = failed;
                main.post(() -> {
                    if (mySeq != cinemaSeq) {
                        return;
                    }
                    cinemaLoading = false;
                    if (error || result == null) {
                        cinemaError = "Couldn't load showtimes. Check your internet connection and try again.";
                        if (!cinemaTitlesCountry.equals(usedCountry)) {
                            cinemaTitles = null;
                        }
                    } else {
                        cinemaTitles = result;
                        cinemaTitlesCountry = usedCountry;
                        cinemaError = "";
                    }
                    render(true);
                });
            });
        } catch (Exception e) {
            cinemaLoading = false;
            cinemaError = "Couldn't load showtimes. Try again.";
        }
    }

    private void openWeb(String url, String errorMessage) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(activity, errorMessage, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, errorMessage, Toast.LENGTH_SHORT).show();
        }
    }

    private static String normalizeTheaterUrl(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) {
            return "";
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        return url;
    }

    private boolean isFavoriteTheater(String theaterName) {
        String key = ServiceCatalog.theaterKey("", theaterName);
        for (Favorites.Theater saved : favTheaters) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private void renderTitlesView(LinearLayout parent) {
        TextView intro = tv("Movies and shows you like. They help suggest what to watch next. Add a favorite from a title page, or search below. Your Watch list is now in Search.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText input = new EditText(activity);
        Ui.hint(input, "Add a favorite movie or show");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setSelectAllOnFocus(false);
        input.setText(addSearchQuery);
        input.setBackground(Ui.field());
        input.setPadding(dp(14), 0, dp(10), 0);
        input.setContentDescription("Search a movie or show to add to your favorites");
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

        TextView searchButton = Ui.button(activity, "Search", 12.5f, Ui.BTN_PRIMARY);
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

        if (favoriteTitles.isEmpty()) {
            add(parent, tv("No favorite movies or shows yet. Search above to add one, or tap Add to favorites on any title page.",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 12, 0, 0);
        } else {
            add(parent, heading("YOUR FAVORITE MOVIES & SHOWS"), MATCH, WRAP, 0, 16, 0, 0);
            for (final Favorites.Title fav : favoriteTitles) {
                add(parent, buildFavoriteTitleCard(fav), MATCH, WRAP, 0, 9, 0, 0);
            }
        }
    }

    private LinearLayout buildAddRow(final JustWatchClient.Title title) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.cardRipple());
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
        int nameHeight = Ui.fitLines(name, 14, 2, 8f);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));
        add(column, tv(metaText(title), 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        final boolean favorite = Favorites.isFavoriteTitle(prefs, title);
        TextView toggle = Ui.button(activity, favorite ? "\u2713 Added" : "Add", 11,
                favorite ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        toggle.setContentDescription(favorite
                ? "Remove " + title.title + " from your favorites"
                : "Add " + title.title + " to your favorites");
        toggle.setOnClickListener(v -> toggleFavoriteTitle(title));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(WRAP, dp(36));
        toggleParams.leftMargin = dp(8);
        row.addView(toggle, toggleParams);
        return row;
    }

    private LinearLayout buildFavoriteTitleCard(final Favorites.Title fav) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.cardRipple());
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
        int nameHeight = Ui.fitLines(name, 15, 2, 8f);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));

        String kind = fav.isShow() ? "TV show" : "Movie";
        String meta = (fav.year > 0 ? fav.year + " \u00B7 " : "") + kind;
        add(column, tv(meta, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        TextView remove = Ui.text(activity, "Remove", 10.5f, Ui.MUTED, true);
        remove.setGravity(Gravity.CENTER);
        remove.setSingleLine(true);
        remove.setMinHeight(dp(34));
        remove.setPadding(dp(10), 0, dp(2), 0);
        remove.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, 0x00000000, 0, 0), 0x33FFFFFF));
        remove.setClickable(true);
        remove.setFocusable(true);
        remove.setContentDescription("Remove " + fav.title + " from your favorites");
        remove.setOnClickListener(v -> removeFavoriteTitle(fav));
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        removeParams.gravity = Gravity.CENTER_VERTICAL;
        card.addView(remove, removeParams);
        return card;
    }

    private void renderHistoryView(LinearLayout parent) {
        TextView intro = tv("Movies and episodes you marked as watched, newest first. Tap a title to open it again.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        if (historyEntries.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No watched titles yet", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Open a movie and tap Mark as watched. On a Plex movie or episode, tap Mark as watched too. They then show here.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
            return;
        }

        add(parent, heading("WATCHED HISTORY"), MATCH, WRAP, 0, 16, 0, 0);
        for (final History.Entry entry : historyEntries) {
            add(parent, buildHistoryCard(entry), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private LinearLayout buildHistoryCard(final History.Entry entry) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.cardRipple());
        card.setPadding(dp(11), dp(11), dp(11), dp(11));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> openHistoryEntry(entry));

        if (entry.isPlex()) {
            FrameLayout box = posterBox("", entry.rowTitle(), dp(58), dp(86));
            card.addView(box, new LinearLayout.LayoutParams(dp(58), dp(86)));
            if (listener != null && entry.thumb != null && !entry.thumb.isEmpty()) {
                ImageView poster = new ImageView(activity);
                poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                box.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));
                listener.loadPlexImage(entry, poster);
            }
        } else {
            card.addView(posterBox(entry.posterUrl, entry.title, dp(58), dp(86)),
                    new LinearLayout.LayoutParams(dp(58), dp(86)));
        }

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        card.addView(column, columnParams);

        TextView name = tv(entry.rowTitle(), 15, Ui.TEXT, true);
        int nameHeight = Ui.fitLines(name, 15, 2, 8f);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));

        String kind = entry.isEpisode() ? "Episode" : "Movie";
        StringBuilder meta = new StringBuilder(kind);
        if (entry.year > 0) {
            meta.append(" \u00B7 ").append(entry.year);
        }
        String when = History.whenText(entry.watchedAt);
        if (!when.isEmpty()) {
            meta.append(" \u00B7 Watched ").append(when);
        }
        TextView metaView = tv(meta.toString(), 11.5f, Ui.MUTED, false);
        metaView.setLineSpacing(0, 1.12f);
        add(column, metaView, MATCH, WRAP, 0, 3, 0, 0);

        TextView remove = Ui.text(activity, "Remove", 10.5f, Ui.MUTED, true);
        remove.setGravity(Gravity.CENTER);
        remove.setSingleLine(true);
        remove.setMinHeight(dp(34));
        remove.setPadding(dp(10), 0, dp(2), 0);
        remove.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, 0x00000000, 0, 0), 0x33FFFFFF));
        remove.setClickable(true);
        remove.setFocusable(true);
        remove.setContentDescription("Remove " + entry.rowTitle() + " from your watched history");
        remove.setOnClickListener(v -> removeHistoryEntry(entry));
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        removeParams.gravity = Gravity.CENTER_VERTICAL;
        card.addView(remove, removeParams);
        return card;
    }

    /** Opens a watched title again: the Plex screen, or the title screen with fresh offers. */
    private void openHistoryEntry(final History.Entry entry) {
        if (listener == null || entry == null) {
            return;
        }
        if (entry.isPlex()) {
            listener.openPlex(entry);
            return;
        }
        final Favorites.Title lookup = entry.toFavoritesTitle();
        final String query = WatchListPane.lookupQuery(lookup);
        if (query.isEmpty()) {
            listener.openTitle(entry.toTitle());
            return;
        }
        final String type = WatchListPane.lookupType(lookup);
        final String usedCountry = country;
        final String usedLanguage = language;
        try {
            pool.execute(() -> {
                JustWatchClient.Title match = null;
                try {
                    List<JustWatchClient.Title> results = JustWatchClient.search(
                            query, usedCountry, usedLanguage, type);
                    match = WatchListPane.bestMatch(results, lookup);
                } catch (Exception ignored) {
                    // Open the saved details below.
                }
                final JustWatchClient.Title open = match != null ? match : entry.toTitle();
                main.post(() -> {
                    if (listener != null) {
                        listener.openTitle(open);
                    }
                });
            });
        } catch (Exception e) {
            listener.openTitle(entry.toTitle());
        }
    }

    private void removeHistoryEntry(History.Entry entry) {
        if (entry == null) {
            return;
        }
        History.remove(prefs, entry.key());
        reloadFavorites();
        render(true);
        Toast.makeText(activity, "Removed from watched history.", Toast.LENGTH_SHORT).show();
    }

    private void renderPicker(LinearLayout parent) {
        TextView intro = tv("Pick the teams you follow. Tap Add to add a team. Their next games then show in Sports under My teams.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 0, 0, 0);

        LinearLayout filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(activity);
        Ui.hint(input, "Find a team");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setSelectAllOnFocus(false);
        input.setText(pickerFilter);
        input.setBackground(Ui.field());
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
        filterRow.addView(input, new LinearLayout.LayoutParams(0, dp(48), 1f));
        TextView find = Ui.button(activity, "Find", 12, Ui.BTN_PRIMARY);
        find.setOnClickListener(v -> {
            pickerFilter = input.getText().toString().trim();
            hideKeyboard(input);
            render(true);
        });
        LinearLayout.LayoutParams findParams = new LinearLayout.LayoutParams(WRAP, dp(48));
        findParams.leftMargin = dp(8);
        filterRow.addView(find, findParams);
        add(parent, filterRow, MATCH, WRAP, 0, 12, 0, 0);

        String leagueValue = pickerLeague.isEmpty() ? "All leagues" : pickerLeague;
        TextView leagueButton = SportsMenu.button(activity, "League", leagueValue,
                pickerLeagueMenuOpen);
        leagueButton.setContentDescription("League menu. Current choice: " + leagueValue);
        leagueButton.setOnClickListener(v -> {
            pickerLeagueMenuOpen = !pickerLeagueMenuOpen;
            render(true);
        });
        add(parent, leagueButton, MATCH, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);

        if (pickerLeagueMenuOpen) {
            LinearLayout panel = SportsMenu.panel(activity);
            panel.addView(SportsMenu.sectionLabel(activity, "CHOOSE A LEAGUE"),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            SportsMenu.addLeagueChoices(activity, panel, pickerLeague, true, label -> {
                pickerLeague = label;
                pickerLeagueMenuOpen = false;
                render(true);
            });
            add(parent, panel, MATCH, WRAP, 0, 8, 0, 0);
        }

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

    private LinearLayout buildPickerTeamRow(final SportsClient.Team team) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.card());
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        FrameLayout logoBox = new FrameLayout(activity);
        logoBox.setBackground(Ui.rounded(Ui.R_CONTROL, Ui.SURFACE_2, 0, 0));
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
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(name, 8f);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        add(column, tv(team.leagueLabel, 11, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

        final boolean favorite = Favorites.isTeamFavorite(prefs, team);
        TextView toggle = Ui.button(activity, favorite ? "\u2713 Added" : "Add", 11,
                favorite ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        toggle.setOnClickListener(v -> {
            Favorites.toggleTeam(prefs, team);
            if (Favorites.isTeamFavorite(prefs, team)) {
                TeamAlerts.ensureScheduled(activity);
                checkTeamAlertsSoon();
            }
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
        pickerLeagueMenuOpen = false;
        pickerFilter = "";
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
        render();
    }

    private void removeTeam(Favorites.Team team) {
        Favorites.removeTeam(prefs, team);
        reloadFavorites();
        render(true);
    }

    /** Runs a team game alert check in the background after a favorite team is added. */
    private void checkTeamAlertsSoon() {
        if (!TeamAlerts.isOn(activity)) {
            return;
        }
        try {
            pool.execute(() -> {
                try {
                    TeamAlerts.checkNow(activity);
                } catch (Exception ignored) {
                    // The next 12-hour check tries again.
                }
            });
        } catch (Exception ignored) {
            // The next 12-hour check tries again.
        }
    }

    private void toggleFavoriteTitle(JustWatchClient.Title title) {
        Favorites.toggleFavoriteTitle(prefs, title);
        reloadFavorites();
        render(true);
    }

    private void removeFavoriteTitle(Favorites.Title fav) {
        Favorites.removeFavoriteTitle(prefs, fav);
        reloadFavorites();
        render(true);
    }

    private void openFavorite(Favorites.Title fav) {
        if (listener == null) {
            return;
        }
        listener.openTitle(fav.toTitle());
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
        box.setBackground(Ui.rounded(Ui.R_CONTROL, color, 0, 0));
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
                return Ui.PURPLE;
            case JustWatchClient.CAT_CINEMA:
                return Ui.RED;
            default:
                return Ui.PURPLE;
        }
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
        return Ui.eyebrow(activity, text);
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private LinearLayout messageCard(String titleText, String bodyText, String actionLabel,
                                     final Runnable action) {
        LinearLayout card = cardBox();
        card.addView(tv(titleText, 16, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(bodyText, 13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        if (actionLabel != null && action != null) {
            TextView button = pillButton(actionLabel, true);
            button.setOnClickListener(v -> action.run());
            add(card, button, WRAP, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
        }
        return card;
    }

    private TextView pillButton(String label, boolean primary) {
        return Ui.button(activity, label, 12, primary ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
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
