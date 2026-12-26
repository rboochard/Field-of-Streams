package com.streamfinder.app;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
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
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Watch list view inside the Search tab. It holds movies and shows the user
 * wants to watch: streaming titles (with links to where to watch them) and
 * Plex items (which open in Plex).
 */
final class WatchListPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String PREF_SORT = "watch_sort";
    private static final String PREF_FILTER = "watch_filter";
    private static final int REQUEST_NOTIFY = 4107;

    interface Listener {
        /** Opens a streaming title detail screen. */
        void openTitle(JustWatchClient.Title title);

        /** Opens a Plex item on the Watch list in Plex. */
        void openPlex(Favorites.Title fav);

        /** Loads a Plex poster with the Plex token, into the given image view. */
        void loadPlexImage(Favorites.Title fav, ImageView target);

        /** Opens a watch link in the service app or website. */
        void openExternal(String url, String errorMessage);

        /** Opens the Services tab. */
        void openServices();
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final ExecutorService pool;
    private final Handler main;
    private final Listener listener;
    private final ImageLoader images = ImageLoader.get();
    private final LinearLayout content;
    /** The "Last checked" line in the alerts card, updated after a background check. */
    private TextView lastCheckedView;

    private String country;
    private String language;
    private String regionPhrase;

    /** Sort order: "recent" (newest first), "now" (Watch now first), "az", or "za". Saved on the phone. */
    private String sortMode = "recent";
    /** Filter: "ALL", "MOVIE", "SHOW", "EPISODE", or "PLEX". Saved on the phone. */
    private String filterMode = "ALL";

    private final List<Favorites.Title> watchTitles = new ArrayList<>();
    private final Map<String, JustWatchClient.Title> availability = new HashMap<>();
    private final Set<String> availLoading = new HashSet<>();
    private final Set<String> availError = new HashSet<>();
    private final Set<String> availMissing = new HashSet<>();

    private boolean loaded = false;
    private boolean dirty = false;
    private boolean regionDirty = false;
    private int availSeq = 0;

    private String addSearchQuery = "";
    private List<JustWatchClient.Title> addResults = null;
    private boolean addSearching = false;
    private String addError = "";
    private int addSeq = 0;

    WatchListPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main,
                  String country, String language, String regionPhrase, Listener listener) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;
        this.country = country;
        this.language = language;
        this.regionPhrase = regionPhrase;
        this.listener = listener;

        String storedSort = prefs.getString(PREF_SORT, "recent");
        sortMode = ("az".equals(storedSort) || "za".equals(storedSort) || "now".equals(storedSort))
                ? storedSort : "recent";
        String storedFilter = prefs.getString(PREF_FILTER, "ALL");
        filterMode = ("MOVIE".equals(storedFilter) || "SHOW".equals(storedFilter)
                || "EPISODE".equals(storedFilter) || "PLEX".equals(storedFilter))
                ? storedFilter : "ALL";

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
    }

    View getView() {
        return content;
    }

    void onShown() {
        reloadWatchList();
        if (!loaded || dirty) {
            dirty = false;
            loaded = true;
            regionDirty = false;
            loadAvailability();
            render();
        } else if (regionDirty) {
            regionDirty = false;
            loadAvailability();
            render();
        } else {
            render();
        }
    }

    /** Marks the list as changed by another screen (detail screen, Plex, Favorites). */
    void notifyChanged() {
        dirty = true;
    }

    void setRegion(String newCountry, String newLanguage, String newRegionPhrase) {
        if (newCountry == null) {
            return;
        }
        boolean changed = !newCountry.equals(country) || !newLanguage.equals(language);
        country = newCountry;
        language = newLanguage;
        regionPhrase = newRegionPhrase;
        WatchAlerts.setRegion(activity, newCountry, newLanguage);
        if (changed) {
            regionDirty = true;
        }
    }

    void refresh() {
        reloadWatchList();
        loadAvailability();
        render();
    }

    void shutdown() {
        availSeq++;
        addSeq++;
    }

    // ---------------------------------------------------------------------
    // Data loading
    // ---------------------------------------------------------------------

    private void reloadWatchList() {
        watchTitles.clear();
        watchTitles.addAll(Favorites.loadWatchList(prefs));
    }

    private void loadAvailability() {
        availSeq++;
        final int mySeq = availSeq;
        availability.clear();
        availLoading.clear();
        availError.clear();
        availMissing.clear();
        final String usedCountry = country;
        final String usedLanguage = language;
        // Plex items get offers too: episodes look up their show title.
        final List<Favorites.Title> titles = new ArrayList<>();
        for (Favorites.Title fav : watchTitles) {
            if (!lookupQuery(fav).isEmpty()) {
                titles.add(fav);
            }
        }
        if (titles.isEmpty()) {
            return;
        }
        for (Favorites.Title fav : titles) {
            availLoading.add(fav.key());
        }
        render();
        for (final Favorites.Title fav : titles) {
            final String key = fav.key();
            try {
                pool.execute(() -> {
                    JustWatchClient.Title match = null;
                    boolean failed = false;
                    try {
                        List<JustWatchClient.Title> results = JustWatchClient.search(
                                lookupQuery(fav), usedCountry, usedLanguage, lookupType(fav));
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
                            WatchAlerts.onMatch(activity, prefs, fav, found);
                        } else {
                            availMissing.add(key);
                        }
                        render();
                    });
                });
            } catch (Exception e) {
                availLoading.remove(key);
                availError.add(key);
            }
        }
    }

    /** Title to search on JustWatch. Plex episodes use their show title. */
    static String lookupQuery(Favorites.Title fav) {
        if (fav == null) {
            return "";
        }
        String title = fav.title == null ? "" : fav.title.trim();
        if (fav.isEpisode()) {
            // A Plex episode on the Watch list keeps "Show \u00B7 S01E01 \u00B7 Title".
            int sep = title.indexOf(" \u00B7 ");
            if (sep > 0) {
                return title.substring(0, sep).trim();
            }
        }
        return title;
    }

    /** Object type for the JustWatch lookup: episodes look up their show. */
    static String lookupType(Favorites.Title fav) {
        if (fav.isShow() || fav.isEpisode()) {
            return "SHOW";
        }
        if ("MOVIE".equals(fav.type) || fav.isPlex()) {
            return "MOVIE";
        }
        return "";
    }

    static JustWatchClient.Title bestMatch(List<JustWatchClient.Title> results,
                                           Favorites.Title fav) {
        if (results == null) {
            return null;
        }
        String wanted = normalize(lookupQuery(fav));
        boolean episode = fav.isEpisode();
        JustWatchClient.Title loose = null;
        for (JustWatchClient.Title item : results) {
            if (item.id != null && !item.id.isEmpty() && item.id.equals(fav.id)) {
                return item;
            }
            if (normalize(item.title).equals(wanted)) {
                if (episode || item.year == 0 || fav.year == 0 || item.year == fav.year) {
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

    private void pruneAvailability() {
        Set<String> keys = new HashSet<>();
        for (Favorites.Title fav : watchTitles) {
            keys.add(fav.key());
        }
        availability.keySet().retainAll(keys);
        availLoading.retainAll(keys);
        availError.retainAll(keys);
        availMissing.retainAll(keys);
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
            render();
            return;
        }
        addSearching = true;
        addError = "";
        addResults = null;
        render();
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
                    render();
                });
            });
        } catch (Exception e) {
            addSearching = false;
            addError = "Couldn't search titles. Try again.";
            render();
        }
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        content.removeAllViews();
        renderContent(content);
    }

    private void renderContent(LinearLayout parent) {
        lastCheckedView = null;
        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText input = new EditText(activity);
        Ui.hint(input, "Add a movie or show");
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
        input.setContentDescription("Search a movie or show to add to your Watch list");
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
        add(parent, searchRow, MATCH, WRAP, 0, 12, 0, 0);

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

        if (watchTitles.isEmpty()) {
            add(parent, tv("Your Watch list is empty. Search above to add a movie or show, or tap Add to Watch list on a title page or a Plex item.",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 12, 0, 0);
            add(parent, buildAlertsCard(), MATCH, WRAP, 0, 16, 0, 0);
            return;
        }

        Map<String, String> nowLabels = watchNowLabels();
        List<Favorites.Title> visible = visibleTitles(nowLabels);
        add(parent, buildFilterChips(), MATCH, WRAP, 0, 14, 0, 0);
        add(parent, buildSortChips(), MATCH, WRAP, 0, 8, 0, 0);

        if (visible.isEmpty()) {
            add(parent, tv(emptyFilterText(), 12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 14, 0, 0);
            TextView showAll = Ui.button(activity, "Show all titles", 11.5f, Ui.BTN_SECONDARY);
            showAll.setContentDescription("Show all titles on your Watch list");
            showAll.setOnClickListener(v -> setFilter("ALL"));
            add(parent, showAll, WRAP, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
        } else {
            for (final Favorites.Title fav : visible) {
                add(parent, buildWatchCard(fav, nowLabels.get(fav.key())), MATCH, WRAP, 0, 9, 0, 0);
            }
        }
        // The alerts card sits below the titles, so the list comes first.
        add(parent, buildAlertsCard(), MATCH, WRAP, 0, 16, 0, 0);
    }

    private View buildFilterChips() {
        HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addChip(scroller, row, "All", filterMode.equals("ALL"), () -> setFilter("ALL"));
        addChip(scroller, row, "Movies", filterMode.equals("MOVIE"), () -> setFilter("MOVIE"));
        addChip(scroller, row, "TV shows", filterMode.equals("SHOW"), () -> setFilter("SHOW"));
        addChip(scroller, row, "Episodes", filterMode.equals("EPISODE"), () -> setFilter("EPISODE"));
        addChip(scroller, row, "Plex", filterMode.equals("PLEX"), () -> setFilter("PLEX"));
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        return scroller;
    }

    /** Card that turns Watch list alerts on or off, and free title and price drop alerts on or off. */
    private View buildAlertsCard() {
        LinearLayout card = cardBox();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        boolean on = WatchAlerts.isOn(activity);
        boolean freeOn = WatchAlerts.isFreeOn(activity);
        boolean priceOn = WatchAlerts.isPriceDropOn(activity);
        String services = WatchAlerts.myServicesText(prefs);
        card.addView(tv("Watch list alerts", 14.5f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        List<String> clauses = new ArrayList<>();
        if (!services.isEmpty()) {
            clauses.add("is on your marked services: " + services);
        }
        if (freeOn) {
            clauses.add("becomes free on any service");
        }
        if (priceOn) {
            clauses.add("has a rent or buy price drop");
        }
        String when = joinClauses(clauses);
        String body;
        if (on) {
            if (!when.isEmpty()) {
                body = "On. You get a phone alert when a title on your Watch list " + when
                        + ". The app checks every 12 hours and when you open this list.";
            } else {
                body = "On, but free titles, price drops, and marked services are all off, so no alerts can show. Turn on Free titles or Price drops, or mark your services on the Services tab.";
            }
        } else if (!when.isEmpty()) {
            body = "Get a phone alert when a title on your Watch list " + when + ".";
        } else {
            body = "Mark your services on the Services tab, or turn on Free titles or Price drops, to get alerts.";
        }
        TextView bodyView = tv(body, 12.5f, Ui.MUTED, false);
        bodyView.setLineSpacing(0, 1.15f);
        add(card, bodyView, MATCH, WRAP, 0, 5, 0, 0);

        if (on) {
            TextView checkedView = tv(lastCheckedText(WatchAlerts.lastChecked(activity)), 12f, Ui.DIM, false);
            lastCheckedView = checkedView;
            add(card, checkedView, MATCH, WRAP, 0, 5, 0, 0);
        }

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (!on && services.isEmpty() && !freeOn && !priceOn) {
            TextView openServices = Ui.button(activity, "Open Services", 12, Ui.BTN_PRIMARY);
            openServices.setContentDescription("Open the Services tab to mark your services");
            openServices.setOnClickListener(v -> {
                if (listener != null) {
                    listener.openServices();
                }
            });
            row.addView(openServices, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));
        } else {
            TextView toggle = Ui.button(activity, on ? "Turn off alerts" : "Turn on alerts", 12,
                    on ? Ui.BTN_SECONDARY : Ui.BTN_PRIMARY);
            toggle.setContentDescription(on
                    ? "Turn off Watch list alerts" : "Turn on Watch list alerts");
            toggle.setOnClickListener(v -> toggleAlerts());
            row.addView(toggle, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));
        }
        add(card, row, MATCH, WRAP, 0, 10, 0, 0);

        // Free titles on or off. Free offers count on any service, not only the marked ones.
        LinearLayout freeRow = new LinearLayout(activity);
        freeRow.setOrientation(LinearLayout.HORIZONTAL);
        freeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView freeToggle = Ui.button(activity, freeOn ? "Free titles: On" : "Free titles: Off", 12,
                freeOn ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        freeToggle.setContentDescription(freeOn
                ? "Alerts for free titles on. Tap to turn off alerts for free titles."
                : "Alerts for free titles off. Tap to turn on alerts for free titles.");
        freeToggle.setOnClickListener(v -> toggleFreeAlerts());
        freeRow.addView(freeToggle, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));
        add(card, freeRow, MATCH, WRAP, 0, 8, 0, 0);

        // Price drops on or off, for rent and buy offers on any service.
        LinearLayout priceRow = new LinearLayout(activity);
        priceRow.setOrientation(LinearLayout.HORIZONTAL);
        priceRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView priceToggle = Ui.button(activity, priceOn ? "Price drops: On" : "Price drops: Off", 12,
                priceOn ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        priceToggle.setContentDescription(priceOn
                ? "Alerts for price drops on. Tap to turn off alerts for price drops."
                : "Alerts for price drops off. Tap to turn on alerts for price drops.");
        priceToggle.setOnClickListener(v -> togglePriceAlerts());
        priceRow.addView(priceToggle, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));
        add(card, priceRow, MATCH, WRAP, 0, 8, 0, 0);
        return card;
    }

    /** Joins alert conditions: "A", "A or B", "A, B, or C". */
    private static String joinClauses(List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                if (i == parts.size() - 1) {
                    builder.append(parts.size() == 2 ? " or " : ", or ");
                } else {
                    builder.append(", ");
                }
            }
            builder.append(parts.get(i));
        }
        return builder.toString();
    }

    /** Text for the "Last checked" line in the alerts card. */
    private String lastCheckedText(long when) {
        if (when <= 0) {
            return "Last checked: Not yet.";
        }
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(when);
        boolean sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR);
        int dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR);
        Date date = new Date(when);
        String time = new SimpleDateFormat("h:mm a", Locale.getDefault()).format(date);
        if (sameYear && dayDiff == 0) {
            return "Last checked: Today, " + time;
        }
        if (sameYear && dayDiff == 1) {
            return "Last checked: Yesterday, " + time;
        }
        String pattern = sameYear ? "MMM d, h:mm a" : "MMM d, yyyy, h:mm a";
        return "Last checked: " + new SimpleDateFormat(pattern, Locale.getDefault()).format(date);
    }

    /** Turns the alerts for rent and buy price drops on or off. */
    private void togglePriceAlerts() {
        boolean wanted = !WatchAlerts.isPriceDropOn(activity);
        WatchAlerts.setPriceDrop(activity, wanted);
        render();
        Toast.makeText(activity, wanted
                ? "Price drop alerts on." : "Price drop alerts off.", Toast.LENGTH_SHORT).show();
        if (wanted && WatchAlerts.isOn(activity)) {
            checkAlertsNow();
        }
    }

    /** Turns the alerts for free titles on or off. */
    private void toggleFreeAlerts() {
        boolean wanted = !WatchAlerts.isFreeOn(activity);
        WatchAlerts.setFree(activity, wanted);
        render();
        Toast.makeText(activity, wanted
                ? "Alerts for free titles on." : "Alerts for free titles off.", Toast.LENGTH_SHORT).show();
        if (wanted && WatchAlerts.isOn(activity)) {
            checkAlertsNow();
        }
    }

    /** Turns alerts on or off, and asks for the notification permission when needed. */
    private void toggleAlerts() {
        if (WatchAlerts.isOn(activity)) {
            WatchAlerts.setOn(activity, false, country, language);
            render();
            Toast.makeText(activity, "Watch list alerts off.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(activity,
                    "Allow notifications so alerts can show. Tap Turn on alerts again after you allow them.",
                    Toast.LENGTH_LONG).show();
            try {
                activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQUEST_NOTIFY);
            } catch (Exception ignored) {
                // The turn-on step checks the permission again.
            }
            return;
        }
        WatchAlerts.setOn(activity, true, country, language);
        render();
        Toast.makeText(activity, "Watch list alerts are on.", Toast.LENGTH_SHORT).show();
        checkAlertsNow();
    }

    /** Alerts for the offers already on screen, then a full check in the background. */
    private void checkAlertsNow() {
        for (final Favorites.Title fav : watchTitles) {
            JustWatchClient.Title match = availability.get(fav.key());
            if (match != null) {
                WatchAlerts.onMatch(activity, prefs, fav, match);
            }
        }
        try {
            pool.execute(() -> {
                try {
                    WatchAlerts.checkNow(activity);
                } catch (Exception ignored) {
                    // The next Watch list load checks again.
                }
                // Update only the "Last checked" line, so typing in the search field is not lost.
                main.post(() -> {
                    TextView view = lastCheckedView;
                    if (view != null && WatchAlerts.isOn(activity)) {
                        view.setText(lastCheckedText(WatchAlerts.lastChecked(activity)));
                    }
                });
            });
        } catch (Exception ignored) {
            // The next Watch list load checks again.
        }
    }

    private View buildSortChips() {
        HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addChip(scroller, row, "Recently added", sortMode.equals("recent"), () -> setSort("recent"));
        addChip(scroller, row, "Watch now first", sortMode.equals("now"), () -> setSort("now"));
        addChip(scroller, row, "A to Z", sortMode.equals("az"), () -> setSort("az"));
        addChip(scroller, row, "Z to A", sortMode.equals("za"), () -> setSort("za"));
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        return scroller;
    }

    private void addChip(final HorizontalScrollView scroller, LinearLayout row,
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
    }

    /** Labels for titles the user can watch now, by title key: "Free" or "On my services". */
    private Map<String, String> watchNowLabels() {
        Map<String, String> labels = new HashMap<>();
        Set<String> mine = WatchAlerts.myServices(prefs);
        for (Favorites.Title fav : watchTitles) {
            if (fav == null || fav.isPlex()) {
                continue;
            }
            JustWatchClient.Title match = availability.get(fav.key());
            if (match == null || match.offers == null) {
                continue;
            }
            String label = WatchNow.label(match, mine);
            if (!label.isEmpty()) {
                labels.put(fav.key(), label);
            }
        }
        return labels;
    }

    /** Titles that pass the filter, in the chosen sort order. */
    private List<Favorites.Title> visibleTitles(final Map<String, String> nowLabels) {
        List<Favorites.Title> list = new ArrayList<>();
        for (Favorites.Title fav : watchTitles) {
            if (matchesFilter(fav)) {
                list.add(fav);
            }
        }
        if ("az".equals(sortMode) || "za".equals(sortMode)) {
            final boolean backwards = "za".equals(sortMode);
            Collections.sort(list, new Comparator<Favorites.Title>() {
                @Override
                public int compare(Favorites.Title a, Favorites.Title b) {
                    String left = sortTitle(a);
                    String right = sortTitle(b);
                    int result = left.compareToIgnoreCase(right);
                    if (result == 0) {
                        result = left.compareTo(right);
                    }
                    return backwards ? -result : result;
                }
            });
        } else {
            // Recently added: newest first. New titles are added at the end of the saved list.
            Collections.reverse(list);
            if ("now".equals(sortMode)) {
                // Titles with a label come first. The sort is stable, so each group stays newest first.
                Collections.sort(list, new Comparator<Favorites.Title>() {
                    @Override
                    public int compare(Favorites.Title a, Favorites.Title b) {
                        return Boolean.compare(nowLabels.get(a.key()) == null,
                                nowLabels.get(b.key()) == null);
                    }
                });
            }
        }
        return list;
    }

    private static String sortTitle(Favorites.Title fav) {
        return fav == null || fav.title == null ? "" : fav.title.trim();
    }

    private boolean matchesFilter(Favorites.Title fav) {
        if ("MOVIE".equals(filterMode)) {
            return !fav.isShow() && !fav.isEpisode();
        }
        if ("SHOW".equals(filterMode)) {
            return fav.isShow();
        }
        if ("EPISODE".equals(filterMode)) {
            return fav.isEpisode();
        }
        if ("PLEX".equals(filterMode)) {
            return fav.isPlex();
        }
        return true;
    }

    private String emptyFilterText() {
        if ("MOVIE".equals(filterMode)) {
            return "No movies on your Watch list.";
        }
        if ("SHOW".equals(filterMode)) {
            return "No TV shows on your Watch list.";
        }
        if ("EPISODE".equals(filterMode)) {
            return "No episodes on your Watch list.";
        }
        if ("PLEX".equals(filterMode)) {
            return "No Plex items on your Watch list.";
        }
        return "No titles to show.";
    }

    private void setSort(String mode) {
        String wanted = ("az".equals(mode) || "za".equals(mode) || "now".equals(mode)) ? mode : "recent";
        if (wanted.equals(sortMode)) {
            return;
        }
        sortMode = wanted;
        prefs.edit().putString(PREF_SORT, sortMode).apply();
        render();
    }

    private void setFilter(String mode) {
        String wanted = ("MOVIE".equals(mode) || "SHOW".equals(mode)
                || "EPISODE".equals(mode) || "PLEX".equals(mode)) ? mode : "ALL";
        if (wanted.equals(filterMode)) {
            return;
        }
        filterMode = wanted;
        prefs.edit().putString(PREF_FILTER, filterMode).apply();
        render();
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

        row.addView(posterBox(title.posterUrl, title.title),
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

        final boolean onList = Favorites.isOnWatchList(prefs, title);
        TextView toggle = Ui.button(activity, onList ? "\u2713 Added" : "Add", 11,
                onList ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        toggle.setContentDescription(onList
                ? "Remove " + title.title + " from your Watch list"
                : "Add " + title.title + " to your Watch list");
        toggle.setOnClickListener(v -> toggleWatchTitle(title));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(WRAP, dp(36));
        toggleParams.leftMargin = dp(8);
        row.addView(toggle, toggleParams);
        return row;
    }

    private LinearLayout buildWatchCard(final Favorites.Title fav, String nowLabel) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.cardRipple());
        card.setPadding(dp(11), dp(11), dp(11), dp(11));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            if (fav.isPlex()) {
                if (listener != null) {
                    listener.openPlex(fav);
                }
            } else {
                openWatchTitle(fav);
            }
        });

        if (fav.isPlex()) {
            FrameLayout box = posterBox("", fav.title);
            card.addView(box, new LinearLayout.LayoutParams(dp(58), dp(86)));
            if (listener != null && !fav.thumb.isEmpty()) {
                ImageView poster = new ImageView(activity);
                poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                box.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));
                listener.loadPlexImage(fav, poster);
            }
        } else {
            card.addView(posterBox(fav.posterUrl, fav.title),
                    new LinearLayout.LayoutParams(dp(58), dp(86)));
        }

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        card.addView(column, columnParams);

        // Title and meta on the left, Remove at the right of the same row.
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.TOP);

        LinearLayout titleColumn = new LinearLayout(activity);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        topRow.addView(titleColumn, new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView name = tv(fav.title, 15, Ui.TEXT, true);
        int nameHeight = Ui.fitLines(name, 15, 2, 8f);
        titleColumn.addView(name, new LinearLayout.LayoutParams(MATCH, nameHeight));

        String kind = fav.isEpisode() ? "Episode" : (fav.isShow() ? "TV show" : "Movie");
        String meta = (fav.year > 0 ? fav.year + " \u00B7 " : "") + kind;
        add(titleColumn, tv(meta, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        if (nowLabel != null && !nowLabel.isEmpty()) {
            // Small label under the meta line: Free, or on a subscription service the user marked.
            int color = WatchNow.FREE.equals(nowLabel) ? Ui.GREEN : Ui.BLUE;
            TextView badge = tv(nowLabel, 10, color, true);
            badge.setMaxLines(1);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(badge, 8f);
            badge.setPadding(dp(7), dp(4), dp(7), dp(4));
            badge.setBackground(Ui.rounded(Ui.R_SMALL, Ui.withAlpha(color, 0.16f), 0, 0));
            add(titleColumn, badge, WRAP, WRAP, 0, 5, 0, 0);
        }

        TextView remove = Ui.text(activity, "Remove", 10.5f, Ui.MUTED, true);
        remove.setGravity(Gravity.CENTER);
        remove.setSingleLine(true);
        remove.setMinHeight(dp(34));
        remove.setPadding(dp(10), 0, dp(2), 0);
        remove.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, 0x00000000, 0, 0), 0x33FFFFFF));
        remove.setClickable(true);
        remove.setFocusable(true);
        remove.setContentDescription("Remove " + fav.title + " from your Watch list");
        remove.setOnClickListener(v -> removeWatchTitle(fav));
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        removeParams.leftMargin = dp(6);
        topRow.addView(remove, removeParams);
        column.addView(topRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (fav.isPlex()) {
            add(column, tv("On your Plex", 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 4, 0, 0);
        }
        addWatchActions(column, fav);
        return card;
    }

    /** Adds the where-to-watch line and the service buttons that open a watch link. */
    private void addWatchActions(LinearLayout column, Favorites.Title fav) {
        String key = fav.key();
        JustWatchClient.Title match = null;
        if (availLoading.contains(key) || (!availability.containsKey(key)
                && !availError.contains(key) && !availMissing.contains(key))) {
            add(column, tv("Checking where to watch\u2026", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
        } else if (availError.contains(key)) {
            add(column, tv("Couldn't check where to watch.", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
        } else if (availMissing.contains(key)) {
            add(column, tv("Not found in " + regionPhrase + ".", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 6, 0, 0);
        } else {
            match = availability.get(key);
            if (match == null) {
                add(column, tv("Checking where to watch\u2026", 11.5f, Ui.MUTED, false),
                        MATCH, WRAP, 0, 6, 0, 0);
            } else if (match.offers.isEmpty()) {
                add(column, tv("Not streaming or in theaters in " + regionPhrase + " right now.",
                                11.5f, Ui.MUTED, false),
                        MATCH, WRAP, 0, 6, 0, 0);
            }
        }

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        // At large text each button gets its own full-width row, so the labels stay whole.
        final boolean stackButtons = activity.getResources().getConfiguration().fontScale >= 1.4f;
        if (stackButtons) {
            buttons.setOrientation(LinearLayout.VERTICAL);
        }

        if (fav.isPlex()) {
            TextView open = Ui.button(activity, "Open", 10.5f, Ui.BTN_PRIMARY);
            open.setPadding(dp(12), 0, dp(12), 0);
            open.setContentDescription("Open " + fav.title + " in Plex");
            open.setOnClickListener(v -> {
                if (listener != null) {
                    listener.openPlex(fav);
                }
            });
            LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(
                    stackButtons ? MATCH : WRAP, dp(34));
            openParams.rightMargin = stackButtons ? 0 : dp(6);
            openParams.bottomMargin = stackButtons ? dp(6) : 0;
            buttons.addView(open, openParams);
        }

        if (match != null && !match.offers.isEmpty()) {
            // Best offers first. One button per service, so two HBO Max offers do not both show.
            List<JustWatchClient.Offer> choices = watchChoices(match);
            int shown = Math.min(2, choices.size());
            for (int i = 0; i < shown; i++) {
                final JustWatchClient.Offer offer = choices.get(i);
                TextView button = Ui.button(activity, watchLabel(offer), 10.5f, Ui.BTN_SECONDARY);
                button.setPadding(dp(8), 0, dp(8), 0);
                button.setContentDescription("Watch " + lookupQuery(fav) + " on "
                        + ServiceCatalog.shortName(offer.service));
                button.setOnClickListener(v -> openWatchLink(offer));
                // Service buttons share the free space, so Remove always fits at the right.
                LinearLayout.LayoutParams buttonParams = stackButtons
                        ? new LinearLayout.LayoutParams(MATCH, dp(34))
                        : new LinearLayout.LayoutParams(0, dp(34), 1f);
                buttonParams.rightMargin = stackButtons ? 0 : dp(6);
                if (stackButtons && i > 0) {
                    buttonParams.topMargin = dp(6);
                }
                buttons.addView(button, buttonParams);
            }
            if (choices.size() > shown) {
                TextView more = tv("+" + (choices.size() - shown), 10, Ui.DIM, true);
                LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(WRAP, WRAP);
                moreParams.rightMargin = dp(2);
                buttons.addView(more, moreParams);
            }
        }

        if (buttons.getChildCount() > 0) {
            add(column, buttons, MATCH, WRAP, 0, 8, 0, 0);
        }
    }

    /** Offers with a link, best first, with one entry per service brand. */
    private static List<JustWatchClient.Offer> watchChoices(JustWatchClient.Title match) {
        List<JustWatchClient.Offer> sorted = new ArrayList<>(match.offers);
        Collections.sort(sorted, new Comparator<JustWatchClient.Offer>() {
            @Override
            public int compare(JustWatchClient.Offer a, JustWatchClient.Offer b) {
                return Integer.compare(a.rank, b.rank);
            }
        });
        Set<String> unique = new LinkedHashSet<>();
        List<JustWatchClient.Offer> choices = new ArrayList<>();
        for (JustWatchClient.Offer offer : sorted) {
            if (offer.url.isEmpty()) {
                continue;
            }
            if (unique.add(ServiceCatalog.brandFor(offer.service))) {
                choices.add(offer);
            }
        }
        return choices;
    }

    /** Button label: the service name, with $ for rent and buy. Ticket sellers show their name. */
    private static String watchLabel(JustWatchClient.Offer offer) {
        String name = ServiceCatalog.shortName(offer.service);
        return offer.isPaid() ? "$ " + name : name;
    }

    private void openWatchLink(JustWatchClient.Offer offer) {
        if (offer == null || offer.url.isEmpty()) {
            return;
        }
        String message = offer.isInTheaters()
                ? "Opening " + offer.service + " for showtimes and tickets."
                : "Opening " + ServiceCatalog.shortName(offer.service) + ". Sign in there to watch.";
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        // Open the title inside the service app when that app is on the phone.
        if (ServiceApps.openInApp(activity, offer)) {
            return;
        }
        if (listener != null) {
            listener.openExternal(offer.url, "Could not open " + offer.service + ".");
        }
    }

    // ---------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------

    private void toggleWatchTitle(JustWatchClient.Title title) {
        boolean added = Favorites.toggleWatchTitle(prefs, title);
        WidgetProvider.refresh(activity);
        reloadWatchList();
        if (added) {
            loadAvailability();
        } else {
            pruneAvailability();
        }
        render();
    }

    private void removeWatchTitle(Favorites.Title fav) {
        Favorites.removeFromWatchList(prefs, fav);
        WidgetProvider.refresh(activity);
        reloadWatchList();
        pruneAvailability();
        render();
    }

    private void openWatchTitle(Favorites.Title fav) {
        if (listener == null) {
            return;
        }
        JustWatchClient.Title match = availability.get(fav.key());
        if (match == null) {
            match = fav.toTitle();
        }
        listener.openTitle(match);
    }

    // ---------------------------------------------------------------------
    // Small UI helpers
    // ---------------------------------------------------------------------

    private FrameLayout posterBox(String url, String title) {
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
            TextView button = Ui.button(activity, actionLabel, 12, Ui.BTN_PRIMARY);
            button.setOnClickListener(v -> action.run());
            add(card, button, WRAP, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
        }
        return card;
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
