package com.streamfinder.app;

import android.app.Activity;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** League and Team menu pieces shared by the Sports tab and the Favorites team picker. */
final class SportsMenu {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    interface LeagueChoice {
        void onLeague(String label);
    }

    private SportsMenu() {}

    /** Two-line classic button: small caption and caret above the current choice. */
    static TextView button(Activity activity, String caption, String value, boolean open) {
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
        button.setMinHeight(Ui.dp(54));
        button.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        button.setLineSpacing(0, 1.05f);
        return button;
    }

    static LinearLayout panel(Activity activity) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.rounded(10, Ui.SURFACE, 1, Ui.OUTLINE));
        panel.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
        return panel;
    }

    static TextView sectionLabel(Activity activity, String text) {
        TextView view = Ui.text(activity, text, 10.5f, Ui.ACCENT, true);
        view.setLetterSpacing(0.12f);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    static void addGroupLabel(Activity activity, LinearLayout panel, String text) {
        TextView label = Ui.text(activity, text, 10, Ui.DIM, true);
        label.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.setMargins(0, Ui.dp(14), 0, 0);
        panel.addView(label, params);
    }

    /** Adds the All leagues button (when asked) and the grouped league grid to a panel. */
    static void addLeagueChoices(Activity activity, LinearLayout panel, String selectedLeague,
                                 boolean includeAll, final LeagueChoice listener) {
        if (includeAll) {
            TextView all = Ui.button(activity, "All leagues", 12,
                    selectedLeague.isEmpty() ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            all.setContentDescription("All leagues" + (selectedLeague.isEmpty() ? ", selected" : ""));
            all.setOnClickListener(v -> listener.onLeague(""));
            LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(MATCH, Ui.dp(42));
            allParams.topMargin = Ui.dp(8);
            panel.addView(all, allParams);
        }

        List<String> national = new ArrayList<>();
        List<String> soccer = new ArrayList<>();
        for (SportsClient.League league : SportsClient.LEAGUES) {
            if (league.path.startsWith("soccer/")) {
                soccer.add(league.label);
            } else {
                national.add(league.label);
            }
        }
        addGroupLabel(activity, panel, "TEAMS AND GAMES");
        addGrid(activity, panel, national, selectedLeague, listener);
        addGroupLabel(activity, panel, "SOCCER LEAGUES");
        addGrid(activity, panel, soccer, selectedLeague, listener);
    }

    private static void addGrid(Activity activity, LinearLayout panel, List<String> labels,
                                String selectedLeague, final LeagueChoice listener) {
        final int columns = 2;
        LinearLayout row = null;
        for (int i = 0; i < labels.size(); i++) {
            int column = i % columns;
            if (column == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
                rowParams.topMargin = Ui.dp(6);
                panel.addView(row, rowParams);
            }
            final String label = labels.get(i);
            boolean selected = selectedLeague.equals(label);
            TextView button = Ui.button(activity, label, 11,
                    selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            button.setPadding(Ui.dp(6), 0, Ui.dp(6), 0);
            button.setContentDescription(label + (selected ? ", selected" : ""));
            button.setOnClickListener(v -> listener.onLeague(label));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Ui.dp(40), 1f);
            if (column != 0) {
                params.leftMargin = Ui.dp(6);
            }
            row.addView(button, params);
        }
        if (row != null) {
            int remainder = labels.size() % columns;
            for (int i = remainder; i != 0 && i < columns; i++) {
                View spacer = new View(activity);
                LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerParams.leftMargin = Ui.dp(6);
                row.addView(spacer, spacerParams);
            }
        }
    }
}
