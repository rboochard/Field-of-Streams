package com.streamfinder.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/** Colors, shapes and text helpers shared by the app screens. */
public final class Ui {
    private Ui() {}

    public static final int BG = 0xFF0B1220;
    public static final int SURFACE = 0xFF131C2E;
    public static final int SURFACE_2 = 0xFF1B2740;
    public static final int OUTLINE = 0xFF2A3955;
    public static final int TEXT = 0xFFF4F7FB;
    public static final int MUTED = 0xFFA8B5CC;
    public static final int DIM = 0xFF7F8EA6;
    public static final int ACCENT = 0xFFFFB020;
    public static final int ON_ACCENT = 0xFF1A1204;
    public static final int TEAL = 0xFF4CD6C6;
    public static final int GREEN = 0xFF35D07F;
    public static final int BLUE = 0xFF4CC9F0;
    public static final int PURPLE = 0xFFD98CFF;
    public static final int RED = 0xFFFF6B6B;

    /** Classic raised button with an amber face. */
    public static final int BTN_PRIMARY = 0;
    /** Classic raised button with a dark blue face. */
    public static final int BTN_SECONDARY = 1;

    /** Corner radius for cards, panels, list rows, and notices. */
    public static final float R_CARD = 16f;
    /** Corner radius for buttons, chips, inputs, and small tiles. */
    public static final float R_CONTROL = 12f;
    /** Corner radius for small tags and badges. */
    public static final float R_SMALL = 8f;

    /** Height of a normal button or chip. */
    public static final int BTN_HEIGHT = 38;
    /** Height of a small button inside a list row. */
    public static final int BTN_SMALL = 34;
    /** Height of a chip in a filter or tab row. */
    public static final int CHIP_HEIGHT = 38;

    public static int dp(float value) {
        return Math.round(value * Resources.getSystem().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(float radiusDp, int fillColor, float strokeDp, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setColor(fillColor);
        if (strokeDp > 0f) {
            drawable.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        }
        return drawable;
    }

    public static Drawable ripple(Drawable content, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    /** Standard card, panel, list row, or notice: a rounded box with a thin outline. */
    public static GradientDrawable card() {
        return rounded(R_CARD, SURFACE, 1, OUTLINE);
    }

    /** Card background that shows a press ripple. */
    public static Drawable cardRipple() {
        return ripple(card(), 0x22FFFFFF);
    }

    /** Text field or search box: a darker well with a thin outline, so it does not look like a card. */
    public static GradientDrawable field() {
        return rounded(R_CONTROL, BG, 1, OUTLINE);
    }

    private static GradientDrawable classicFace(int top, int bottom, int border) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(R_CONTROL));
        drawable.setStroke(Math.max(2, dp(1.5f)), border);
        return drawable;
    }

    /** Raised, bordered button background. The face shades darker while pressed. */
    public static Drawable classic(int kind) {
        StateListDrawable states = new StateListDrawable();
        if (kind == BTN_PRIMARY) {
            states.addState(new int[]{android.R.attr.state_pressed},
                    classicFace(0xFFD08B0C, 0xFFB47506, 0xFF573500));
            states.addState(new int[]{-android.R.attr.state_enabled},
                    classicFace(0xFF5C4A28, 0xFF4A3A1E, 0xFF3A2E18));
            states.addState(new int[]{},
                    classicFace(0xFFFFC24A, 0xFFE0960F, 0xFF6B4300));
        } else {
            states.addState(new int[]{android.R.attr.state_pressed},
                    classicFace(0xFF1C2944, 0xFF141D31, 0xFF425B85));
            states.addState(new int[]{-android.R.attr.state_enabled},
                    classicFace(0xFF1A2336, 0xFF161E2F, 0xFF2A3955));
            states.addState(new int[]{},
                    classicFace(0xFF33476F, 0xFF1E2B47, 0xFF5B78A8));
        }
        return states;
    }

    /** Applies the classic button look and label rules to a text view. */
    public static void styleButton(TextView view, int kind) {
        boolean primary = kind == BTN_PRIMARY;
        view.setBackground(classic(kind));
        view.setTextColor(primary ? ON_ACCENT : TEXT);
        view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        view.setAllCaps(true);
        view.setLetterSpacing(0.06f);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setMinHeight(dp(BTN_HEIGHT));
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setClickable(true);
        view.setFocusable(true);
    }

    public static TextView button(Context context, CharSequence label, float sizeSp, int kind) {
        TextView view = text(context, label, sizeSp, TEXT, true);
        styleButton(view, kind);
        return view;
    }

    /** Page title in the top bar of every tab. */
    public static TextView headerTitle(Context context, CharSequence label) {
        return text(context, label, 25, TEXT, true);
    }

    /** The round-style "i" button that opens the About dialog. Same size and look on every tab. */
    public static TextView infoButton(Context context, View.OnClickListener onClick) {
        TextView view = button(context, "i", 14, BTN_SECONDARY);
        view.setLetterSpacing(0);
        view.setPadding(0, 0, 0, 0);
        view.setContentDescription("About Field of Streams");
        view.setOnClickListener(onClick);
        return view;
    }

    /** Small amber label above a section of content. */
    public static TextView eyebrow(Context context, CharSequence label) {
        TextView view = text(context, label, 11, ACCENT, true);
        view.setLetterSpacing(0.12f);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /** Chip for filter and tab rows: primary face when selected, secondary when not. */
    public static TextView chip(Context context, CharSequence label, boolean selected) {
        return button(context, label, 12, selected ? BTN_PRIMARY : BTN_SECONDARY);
    }

    public static TextView text(Context context, CharSequence value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.round(255f * Math.max(0f, Math.min(1f, alpha)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    public static int contrastText(int background) {
        double r = ((background >> 16) & 0xFF) / 255.0;
        double g = ((background >> 8) & 0xFF) / 255.0;
        double b = (background & 0xFF) / 255.0;
        double luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return luminance > 0.55 ? 0xFF10151F : 0xFFFFFFFF;
    }
}
