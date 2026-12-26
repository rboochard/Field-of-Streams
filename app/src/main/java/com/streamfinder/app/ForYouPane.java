package com.streamfinder.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * For you tab: titles suggested from the user's favorite movies and shows and
 * from the Watch list, with JustWatch similar titles. Suggestions show a Free
 * or On my services label, and the user can hide a suggestion or add it to the
 * Watch list.
 */
final class ForYouPane {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MAX_SUGGESTIONS = 12;
    private static final int MAX_FAVORITE_SEEDS = 3;
    private static final int MAX_WATCH_SEEDS = 2;
    private static final String PREF_HIDDEN = "foryou_hidden";
    private static final String PREF_WATCHABLE = "foryou_watchable";

    interface Listener {
        /** Opens a title detail screen. */
        void openTitle(JustWatchClient.Title title);

        /** The Watch list changed here (a suggestion was added to it). */
        void watchChanged();
    }

    private static final class Suggestion {
        JustWatchClient.Title title;
        String reason;
        String label = "";
    }

    private static final class Seed {
        Favorites.Title item;
        String reason;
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

    private final List<Favorites.Title> favoriteTitles = new ArrayList<>();
    private final List<Favorites.Title> watchTitles = new ArrayList<>();
    private final List<Suggestion> suggestions = new ArrayList<>();
    private boolean suggestionsLoading = false;
    private String suggestionsError = "";
    private int suggestSeq = 0;
    private boolean watchableOnly = false;

    private boolean regionDirty = false;
    /** Keys of the titles the current suggestions came from. */
    private String loadedSeeds = "";

    ForYouPane(Activity activity, SharedPreferences prefs, ExecutorService pool, Handler main,
               String country, String language, Listener listener, final Runnable onAbout) {
        this.activity = activity;
        this.prefs = prefs;
        this.pool = pool;
        this.main = main;
        this.country = country;
        this.language = language;
        this.listener = listener;
        this.watchableOnly = prefs.getBoolean(PREF_WATCHABLE, false);

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        header.addView(Ui.headerTitle(activity, "For you"), new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refresh = Ui.button(activity, "Refresh", 12, Ui.BTN_SECONDARY);
        refresh.setContentDescription("Refresh suggestions");
        refresh.setOnClickListener(v -> refreshAll());
        header.addView(refresh, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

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
        reloadTitles();
        String seeds = seedKey();
        // Load again when the favorites, the Watch list, or the region changed since the last load.
        if (regionDirty || !seeds.equals(loadedSeeds)) {
            regionDirty = false;
            loadedSeeds = seeds;
            loadSuggestions();
        } else {
            render();
        }
    }

    void setRegion(String newCountry, String newLanguage) {
        if (newCountry == null) {
            return;
        }
        boolean changed = !newCountry.equals(country) || !newLanguage.equals(language);
        country = newCountry;
        language = newLanguage;
        if (changed) {
            regionDirty = true;
        }
    }

    void shutdown() {
        suggestSeq++;
    }

    private void refreshAll() {
        reloadTitles();
        regionDirty = false;
        loadedSeeds = seedKey();
        loadSuggestions();
    }

    private void reloadTitles() {
        favoriteTitles.clear();
        favoriteTitles.addAll(Favorites.loadFavoriteTitles(prefs));
        watchTitles.clear();
        watchTitles.addAll(Favorites.loadWatchList(prefs));
    }

    /** Keys of the titles that seed the suggestions. Plex items do not suggest titles. */
    private String seedKey() {
        StringBuilder builder = new StringBuilder();
        for (Favorites.Title fav : favoriteTitles) {
            if (!fav.isPlex()) {
                builder.append(fav.key()).append('\n');
            }
        }
        builder.append("--\n");
        for (Favorites.Title fav : watchTitles) {
            if (!fav.isPlex()) {
                builder.append(fav.key()).append('\n');
            }
        }
        return builder.toString();
    }

    /** Seeds: up to 3 favorite titles, then up to 2 titles from the Watch list. */
    private List<Seed> buildSeeds() {
        List<Seed> seeds = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Favorites.Title fav : favoriteTitles) {
            if (seeds.size() >= MAX_FAVORITE_SEEDS) {
                break;
            }
            if (fav.isPlex() || !used.add(fav.key())) {
                continue;
            }
            Seed seed = new Seed();
            seed.item = fav;
            seed.reason = "Because you like " + fav.title;
            seeds.add(seed);
        }
        int watchSeeds = 0;
        for (Favorites.Title fav : watchTitles) {
            if (watchSeeds >= MAX_WATCH_SEEDS) {
                break;
            }
            if (fav.isPlex() || used.contains(fav.key())) {
                continue;
            }
            used.add(fav.key());
            Seed seed = new Seed();
            seed.item = fav;
            seed.reason = "Because " + fav.title + " is on your Watch list";
            seeds.add(seed);
            watchSeeds++;
        }
        return seeds;
    }

    /** Finds titles like the user's favorites and Watch list, with JustWatch similar titles. */
    private void loadSuggestions() {
        suggestSeq++;
        final int mySeq = suggestSeq;
        suggestions.clear();
        suggestionsError = "";
        suggestionsLoading = false;
        final List<Seed> seeds = buildSeeds();
        if (seeds.isEmpty()) {
            render();
            return;
        }
        suggestionsLoading = true;
        render();
        final String usedCountry = country;
        final String usedLanguage = language;
        final int total = seeds.size();
        final int[] pending = {total};
        final int[] failures = {0};
        for (int i = 0; i < total; i++) {
            final Seed seed = seeds.get(i);
            try {
                pool.execute(() -> {
                    List<JustWatchClient.Title> found = null;
                    boolean failed = false;
                    try {
                        found = JustWatchClient.similar(seed.item.title, seed.item.type, usedCountry,
                                usedLanguage, 6);
                    } catch (Exception e) {
                        failed = true;
                    }
                    final List<JustWatchClient.Title> result = found;
                    final boolean error = failed;
                    main.post(() -> {
                        if (mySeq != suggestSeq) {
                            return;
                        }
                        pending[0]--;
                        if (error) {
                            failures[0]++;
                        } else if (result != null) {
                            for (JustWatchClient.Title title : result) {
                                addSuggestion(title, seed.reason);
                            }
                        }
                        if (pending[0] <= 0) {
                            suggestionsLoading = false;
                            if (suggestions.isEmpty() && failures[0] >= total) {
                                suggestionsError = "Couldn't load suggestions. Check your internet connection and try again.";
                            }
                            render();
                        }
                    });
                });
            } catch (Exception e) {
                pending[0]--;
                failures[0]++;
            }
        }
        if (pending[0] <= 0) {
            // No request could start. Show the error instead of a loading note.
            suggestionsLoading = false;
            suggestionsError = "Couldn't load suggestions. Check your internet connection and try again.";
            render();
        }
    }

    private Set<String> hiddenKeys() {
        Set<String> hidden = new HashSet<>();
        String raw = prefs.getString(PREF_HIDDEN, "");
        for (String part : raw.split("\n")) {
            String key = part.trim();
            if (!key.isEmpty()) {
                hidden.add(key);
            }
        }
        return hidden;
    }

    private void addSuggestion(JustWatchClient.Title title, String reason) {
        if (title == null || suggestions.size() >= MAX_SUGGESTIONS) {
            return;
        }
        String key = suggestionKey(title);
        if (hiddenKeys().contains(key)) {
            return;
        }
        for (Favorites.Title fav : favoriteTitles) {
            if (fav.key().equals(key)) {
                return;
            }
        }
        for (Favorites.Title fav : watchTitles) {
            if (fav.key().equals(key)) {
                return;
            }
        }
        for (Suggestion saved : suggestions) {
            if (suggestionKey(saved.title).equals(key)) {
                return;
            }
        }
        Suggestion suggestion = new Suggestion();
        suggestion.title = title;
        suggestion.reason = reason;
        suggestions.add(suggestion);
    }

    private static String suggestionKey(JustWatchClient.Title title) {
        if (title.id != null && !title.id.isEmpty()) {
            return title.id;
        }
        return (title.title + "|" + title.year).toLowerCase(Locale.US);
    }

    private void setWatchableOnly(boolean value) {
        watchableOnly = value;
        prefs.edit().putBoolean(PREF_WATCHABLE, value).apply();
        render();
    }

    /** Hides a suggestion for good. It stays hidden after Refresh. */
    private void hideSuggestion(Suggestion suggestion) {
        Set<String> hidden = hiddenKeys();
        hidden.add(suggestionKey(suggestion.title));
        prefs.edit().putString(PREF_HIDDEN, TextUtils.join("\n", hidden)).apply();
        render(true);
    }

    private void showHiddenAgain() {
        prefs.edit().remove(PREF_HIDDEN).apply();
        refreshAll();
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        render(false);
    }

    /** Draws the tab again. With keepScroll, it stays at the same place. */
    private void render(boolean keepScroll) {
        final int oldScrollY = scroll.getScrollY();
        content.removeAllViews();
        renderContent(content);
        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    private void renderContent(LinearLayout parent) {
        TextView intro = tv("Titles like your favorites and Watch list, from JustWatch. Tap a suggestion for details and where to watch it. Add one to your Watch list to save it, or tap Not interested to hide it.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        add(parent, intro, MATCH, WRAP, 0, 12, 0, 0);

        Set<String> mine = WatchAlerts.myServices(prefs);
        Set<String> hidden = hiddenKeys();
        List<Suggestion> visible = new ArrayList<>();
        for (Suggestion suggestion : suggestions) {
            suggestion.label = WatchNow.label(suggestion.title, mine);
            if (hidden.contains(suggestionKey(suggestion.title))) {
                continue;
            }
            if (!watchableOnly || !suggestion.label.isEmpty()) {
                visible.add(suggestion);
            }
        }

        String headingText = "SUGGESTED FOR YOU";
        if (watchableOnly && !suggestions.isEmpty()) {
            headingText = "WATCHABLE NOW \u00B7 " + visible.size();
        }
        add(parent, heading(headingText), MATCH, WRAP, 0, 18, 0, 0);

        if (suggestions.isEmpty()) {
            if (buildSeeds().isEmpty()) {
                TextView hint = tv("Add a favorite movie or show on the Favorites tab, or titles to your Watch list. Then this tab suggests other titles you might want to watch.",
                        12.5f, Ui.MUTED, false);
                hint.setLineSpacing(0, 1.15f);
                add(parent, hint, MATCH, WRAP, 0, 8, 0, 0);
                return;
            }
            if (suggestionsLoading) {
                add(parent, tv("Finding titles you might like\u2026", 12.5f, Ui.MUTED, false),
                        MATCH, WRAP, 0, 8, 0, 0);
                return;
            }
            if (!suggestionsError.isEmpty()) {
                add(parent, messageCard("Couldn't load suggestions", suggestionsError, "Try again",
                        () -> loadSuggestions()), MATCH, WRAP, 0, 8, 0, 0);
                return;
            }
            add(parent, tv("No suggestions right now. Tap Refresh to try again, or add more favorites or titles to your Watch list.",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 8, 0, 0);
            return;
        }

        add(parent, buildChips(), MATCH, WRAP, 0, 10, 0, 0);

        if (visible.isEmpty()) {
            String emptyText = watchableOnly
                    ? "No suggestions you can watch now. Tap Refresh to try again, or pick All to see every suggestion."
                    : "All suggestions are hidden.";
            add(parent, tv(emptyText, 12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 10, 0, 0);
            if (watchableOnly) {
                TextView showAll = Ui.button(activity, "Show all suggestions", 11.5f, Ui.BTN_SECONDARY);
                showAll.setContentDescription("Show all suggestions");
                showAll.setOnClickListener(v -> setWatchableOnly(false));
                add(parent, showAll, WRAP, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
            }
        } else {
            for (final Suggestion suggestion : visible) {
                add(parent, buildSuggestionCard(suggestion), MATCH, WRAP, 0, 9, 0, 0);
            }
        }
        if (suggestionsLoading) {
            add(parent, tv("Finding more titles\u2026", 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 8, 0, 0);
        }

        if (!hidden.isEmpty()) {
            TextView showHidden = Ui.button(activity, "Show hidden titles (" + hidden.size() + ")", 11.5f,
                    Ui.BTN_SECONDARY);
            showHidden.setContentDescription("Show hidden titles again");
            showHidden.setOnClickListener(v -> showHiddenAgain());
            add(parent, showHidden, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        }
    }

    private View buildChips() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addChip(row, "All", !watchableOnly, () -> setWatchableOnly(false));
        addChip(row, "Watchable now", watchableOnly, () -> setWatchableOnly(true));
        return row;
    }

    private void addChip(LinearLayout row, String label, boolean selected, final Runnable onClick) {
        TextView chip = Ui.button(activity, label, 12,
                selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        params.rightMargin = dp(8);
        row.addView(chip, params);
    }

    private LinearLayout buildSuggestionCard(final Suggestion suggestion) {
        final JustWatchClient.Title title = suggestion.title;
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.cardRipple());
        card.setPadding(dp(11), dp(11), dp(11), dp(11));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            if (listener != null) {
                listener.openTitle(title);
            }
        });

        card.addView(posterBox(title.posterUrl, title.title),
                new LinearLayout.LayoutParams(dp(58), dp(86)));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        card.addView(column, columnParams);

        if (suggestion.reason != null && !suggestion.reason.isEmpty()) {
            TextView reason = tv(suggestion.reason, 11, Ui.DIM, true);
            reason.setMaxLines(1);
            reason.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(reason, 8f);
            column.addView(reason, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        // Title, meta, and label on the left; Not interested at the right of the same row.
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.TOP);

        LinearLayout titleColumn = new LinearLayout(activity);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        topRow.addView(titleColumn, new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView name = tv(title.title, 15, Ui.TEXT, true);
        int titleHeight = Ui.fitLines(name, 15, 2, 8f);
        titleColumn.addView(name, new LinearLayout.LayoutParams(MATCH, titleHeight));

        add(titleColumn, tv(metaText(title), 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);

        if (!suggestion.label.isEmpty()) {
            int color = WatchNow.FREE.equals(suggestion.label) ? Ui.GREEN : Ui.BLUE;
            TextView badge = tv(suggestion.label, 10, color, true);
            badge.setMaxLines(1);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(badge, 8f);
            badge.setPadding(dp(7), dp(4), dp(7), dp(4));
            badge.setBackground(Ui.rounded(Ui.R_SMALL, Ui.withAlpha(color, 0.16f), 0, 0));
            add(titleColumn, badge, WRAP, WRAP, 0, 5, 0, 0);
        }

        TextView hide = Ui.text(activity, "Not interested", 10.5f, Ui.MUTED, true);
        hide.setGravity(Gravity.CENTER);
        hide.setSingleLine(true);
        hide.setMinHeight(dp(34));
        hide.setPadding(dp(8), 0, dp(2), 0);
        hide.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, 0x00000000, 0, 0), 0x33FFFFFF));
        hide.setClickable(true);
        hide.setFocusable(true);
        hide.setContentDescription("Not interested in " + title.title + ", hide this suggestion");
        hide.setOnClickListener(v -> hideSuggestion(suggestion));
        LinearLayout.LayoutParams hideParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        hideParams.leftMargin = dp(6);
        topRow.addView(hide, hideParams);
        column.addView(topRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        String where = suggestionWhere(title);
        if (!where.isEmpty()) {
            TextView whereView = tv(where, 11.5f, Ui.MUTED, false);
            whereView.setMaxLines(2);
            whereView.setEllipsize(TextUtils.TruncateAt.END);
            add(column, whereView, MATCH, WRAP, 0, 5, 0, 0);
        }

        final boolean onList = Favorites.isOnWatchList(prefs, title);
        TextView watch = Ui.button(activity, onList ? "\u2605 In Watch list" : "\u2606 Add to Watch list",
                10.5f, onList ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        watch.setContentDescription(onList
                ? "Remove " + title.title + " from your Watch list"
                : "Add " + title.title + " to your Watch list");
        watch.setOnClickListener(v -> {
            Favorites.toggleWatchTitle(prefs, title);
            WidgetProvider.refresh(activity);
            if (listener != null) {
                listener.watchChanged();
            }
            // Stay at the same place, so the next suggestion stays on screen.
            render(true);
        });
        add(column, watch, WRAP, dp(34), 0, 8, 0, 0);
        return card;
    }

    /** Short line that tells where a suggested title can be watched in the region. */
    private static String suggestionWhere(JustWatchClient.Title title) {
        Set<String> seen = new LinkedHashSet<>();
        StringBuilder line = new StringBuilder();
        for (JustWatchClient.Offer offer : title.offers) {
            String label = offer.isInTheaters() ? "In theaters"
                    : (offer.isPaid() ? "$ " : "") + ServiceCatalog.shortName(offer.service);
            if (!seen.add(label)) {
                continue;
            }
            if (line.length() > 0) {
                line.append(", ");
            }
            line.append(label);
            if (seen.size() >= 3) {
                break;
            }
        }
        return line.length() == 0 ? "" : "Where to watch: " + line;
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
            TextView button = Ui.button(activity, actionLabel, 12, Ui.BTN_PRIMARY);
            button.setOnClickListener(v -> action.run());
            add(card, button, WRAP, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
        }
        return card;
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
