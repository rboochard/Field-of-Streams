package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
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

    private final Activity activity;
    private final ExecutorService pool;
    private final Handler main;
    private final ImageLoader images = ImageLoader.get();
    private final LinearLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final TextView refreshButton;

    private final List<SportsClient.Event> events = new ArrayList<>();
    private boolean loading = false;
    private boolean loaded = false;
    private String error = null;
    private String selectedLeague = "";
    private int seq = 0;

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

        refreshButton = tv("Refresh", 12, Ui.ACCENT, true);
        refreshButton.setGravity(Gravity.CENTER);
        refreshButton.setPadding(dp(13), 0, dp(13), 0);
        refreshButton.setBackground(Ui.ripple(Ui.rounded(16, Ui.SURFACE_2, 1, Ui.OUTLINE), 0x33FFFFFF));
        refreshButton.setOnClickListener(v -> load());
        header.addView(refreshButton, new LinearLayout.LayoutParams(WRAP, dp(36)));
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
                                if (!selectedLeague.isEmpty() && !hasLeague(selectedLeague)) {
                                    selectedLeague = "";
                                }
                            }
                            render();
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

    private boolean hasLeague(String league) {
        for (SportsClient.Event event : events) {
            if (league.equals(event.leagueLabel)) {
                return true;
            }
        }
        return false;
    }

    private void render() {
        render(false);
    }

    private void render(boolean keepScroll) {
        final int oldScrollY = scroll.getScrollY();
        content.removeAllViews();

        TextView intro = tv("Live games and upcoming matchups from ESPN. Watch buttons open the official app or website.",
                13.5f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        content.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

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

        Map<String, List<SportsClient.Event>> groups = new LinkedHashMap<>();
        for (SportsClient.Event event : events) {
            List<SportsClient.Event> list = groups.get(event.leagueLabel);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(event.leagueLabel, list);
            }
            list.add(event);
        }

        addLeagueFilters(groups.keySet());

        if (groups.isEmpty()) {
            LinearLayout card = cardBox();
            card.addView(tv("No games on the scoreboard right now", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv("Try Refresh later, or choose an earlier date when the season starts.", 13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            add(content, card, MATCH, WRAP, 0, 18, 0, 0);
            addFooter();
            scroll.post(() -> scroll.scrollTo(0, 0));
            return;
        }

        for (Map.Entry<String, List<SportsClient.Event>> entry : groups.entrySet()) {
            if (!selectedLeague.isEmpty() && !selectedLeague.equals(entry.getKey())) {
                continue;
            }
            TextView heading = tv(entry.getKey().toUpperCase(Locale.US), 11.5f, Ui.ACCENT, true);
            heading.setLetterSpacing(0.12f);
            add(content, heading, MATCH, WRAP, 0, 20, 0, 0);
            for (SportsClient.Event event : entry.getValue()) {
                add(content, buildEventCard(event), MATCH, WRAP, 0, 9, 0, 0);
            }
        }

        addFooter();
        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    private void addLeagueFilters(Set<String> leagues) {
        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(14), 0, dp(2));

        addLeagueChip(scroller, row, "All", "");
        for (String league : leagues) {
            addLeagueChip(scroller, row, league, league);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        content.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void addLeagueChip(final HorizontalScrollView scroller, LinearLayout row,
                               String label, final String value) {
        final boolean selected = selectedLeague.equals(value);
        TextView chip = tv(label, 13, selected ? Ui.ON_ACCENT : Ui.MUTED, true);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(15), dp(8), dp(15), dp(8));
        chip.setBackground(selected
                ? Ui.rounded(18, Ui.ACCENT, 0, 0)
                : Ui.ripple(Ui.rounded(18, Ui.SURFACE, 1, Ui.OUTLINE), 0x22FFFFFF));
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> {
            if (!selectedLeague.equals(value)) {
                selectedLeague = value;
                render(true);
            }
        });
        if (selected) {
            chip.post(() -> scroller.scrollTo(Math.max(0, chip.getLeft() - dp(16)), 0));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.rightMargin = dp(8);
        row.addView(chip, params);
    }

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
        TextView retry = tv("Try again", 13, Ui.ON_ACCENT, true);
        retry.setGravity(Gravity.CENTER);
        retry.setPadding(dp(18), 0, dp(18), 0);
        retry.setBackground(Ui.ripple(Ui.rounded(12, Ui.ACCENT, 0, 0), 0x33000000));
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
