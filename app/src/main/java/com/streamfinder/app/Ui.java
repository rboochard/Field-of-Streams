package com.streamfinder.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.Locale;

/** Colors, shapes and text helpers shared by the app screens. */
public final class Ui {
    private Ui() {}

    // Streaming-app look: a near-black stage, white text, and flat white actions.
    public static final int BG = 0xFF08080A;
    public static final int SURFACE = 0xFF16161A;
    public static final int SURFACE_2 = 0xFF303038;
    public static final int OUTLINE = 0xFF2C2C33;
    public static final int FIELD = 0xFF26262D;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int MUTED = 0xFFB8B8C0;
    public static final int DIM = 0xFF8C8C96;
    public static final int ACCENT = 0xFFFFFFFF;
    public static final int ON_ACCENT = 0xFF08080A;
    public static final int TEAL = 0xFF3ED6C4;
    public static final int GREEN = 0xFF46D369;
    public static final int BLUE = 0xFF58A6FF;
    public static final int PURPLE = 0xFFC77DFF;
    public static final int RED = 0xFFFF5A5F;

    /** Flat button with a white face and dark text. */
    public static final int BTN_PRIMARY = 0;
    /** Flat button with a dark gray face and white text. */
    public static final int BTN_SECONDARY = 1;

    /** Corner radius for cards, panels, list rows, and notices. */
    public static final float R_CARD = 14f;
    /** Corner radius for buttons, inputs, and small tiles. */
    public static final float R_CONTROL = 10f;
    /** Corner radius for small tags and badges. */
    public static final float R_SMALL = 6f;
    /** Corner radius that makes a full pill shape. */
    public static final float R_PILL = 999f;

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

    /** Flat card, panel, list row, or notice: a solid box with no outline. */
    public static GradientDrawable card() {
        return rounded(R_CARD, SURFACE, 0, 0);
    }

    /** Card background that shows a press ripple. */
    public static Drawable cardRipple() {
        return ripple(card(), 0x22FFFFFF);
    }

    /** Text field or search box: a flat dark pill with no outline. */
    public static GradientDrawable field() {
        return rounded(R_PILL, FIELD, 0, 0);
    }

    private static Drawable flat(float radiusDp, int fill, int pressed, int disabledFill) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                rounded(radiusDp, pressed, 0, 0));
        states.addState(new int[]{-android.R.attr.state_enabled},
                rounded(radiusDp, disabledFill, 0, 0));
        states.addState(new int[]{},
                rounded(radiusDp, fill, 0, 0));
        return states;
    }

    /** Flat button background. The face shades a little while pressed. No border, no gradient. */
    public static Drawable classic(int kind) {
        if (kind == BTN_PRIMARY) {
            return flat(8, ACCENT, 0xFFD4D4D8, 0xFF44444B);
        }
        return flat(8, SURFACE_2, 0xFF41414C, 0xFF222229);
    }

    /** Applies the flat button look and label rules to a text view. */
    public static void styleButton(TextView view, int kind) {
        boolean primary = kind == BTN_PRIMARY;
        view.setBackground(classic(kind));
        int normal = primary ? ON_ACCENT : TEXT;
        view.setTextColor(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{primary ? 0xFF8B8B93 : DIM, normal}));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setAllCaps(false);
        view.setLetterSpacing(0f);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setMinHeight(dp(BTN_HEIGHT));
        view.setPadding(dp(18), 0, dp(18), 0);
        view.setClickable(true);
        view.setFocusable(true);
        if (view.getAutoSizeTextType() == TextView.AUTO_SIZE_TEXT_TYPE_NONE) {
            fit(view, 7f);
        }
    }

    public static TextView button(Context context, CharSequence label, float sizeSp, int kind) {
        TextView view = text(context, label, sizeSp, TEXT, true);
        styleButton(view, kind);
        return view;
    }

    /** Page title in the top bar of every tab. */
    public static TextView headerTitle(Context context, CharSequence label) {
        TextView view = text(context, label, 28, TEXT, true);
        view.setLetterSpacing(-0.02f);
        return view;
    }

    /** The round "i" button that opens the About dialog. Same size and look on every tab. */
    public static TextView infoButton(Context context, View.OnClickListener onClick) {
        TextView view = text(context, "i", 15, MUTED, true);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER);
        view.setBackground(ripple(rounded(R_PILL, SURFACE_2, 0, 0), 0x33FFFFFF));
        view.setContentDescription("About Field of Streams");
        view.setOnClickListener(onClick);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    /** Section heading in bold white text, for example "Popular Movies". */
    public static TextView eyebrow(Context context, CharSequence label) {
        TextView view = text(context, titleCase(label == null ? "" : label.toString()), 17, TEXT, true);
        view.setLetterSpacing(-0.01f);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        fit(view, 11f);
        return view;
    }

    /** Small muted label inside a panel or menu, for example "Choose a league". */
    public static TextView caption(Context context, CharSequence label) {
        TextView view = text(context, titleCase(label == null ? "" : label.toString()), 12, MUTED, true);
        view.setLetterSpacing(0.02f);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        fit(view, 8f);
        return view;
    }

    /** Flat pill chip for filter rows: white with dark text when selected, dark gray when not. */
    public static TextView chip(Context context, CharSequence label, boolean selected) {
        TextView view = text(context, label, 12.5f, selected ? ON_ACCENT : TEXT, true);
        styleChip(view, selected);
        return view;
    }

    /** Applies the pill chip look to a text view. */
    public static void styleChip(TextView view, boolean selected) {
        view.setBackground(selected
                ? flat(R_PILL, ACCENT, 0xFFD4D4D8, 0xFF44444B)
                : flat(R_PILL, SURFACE_2, 0xFF41414C, 0xFF222229));
        view.setTextColor(selected ? ON_ACCENT : TEXT);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setAllCaps(false);
        view.setLetterSpacing(0f);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setMinHeight(dp(CHIP_HEIGHT));
        view.setPadding(dp(16), 0, dp(16), 0);
        view.setClickable(true);
        view.setFocusable(true);
        if (view.getAutoSizeTextType() == TextView.AUTO_SIZE_TEXT_TYPE_NONE) {
            fit(view, 6f);
        }
    }

    /** True when the phone text size is set large. */
    public static boolean largeText(Context context) {
        return context.getResources().getConfiguration().fontScale >= 1.4f;
    }

    /**
     * Shrinks a title block to fit its lines at large text, so the title does not end in an
     * ellipsis. Call it after the text size is set. Returns the height to use for the view:
     * a fixed height at large text, or WRAP_CONTENT at normal text.
     */
    public static int fitLines(TextView view, float sizeSp, int lines, float minSp) {
        if (!largeText(view.getContext())) {
            return ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        view.setMaxLines(lines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        fit(view, minSp);
        float scaled = view.getResources().getDisplayMetrics().scaledDensity;
        return Math.round(sizeSp * scaled * 1.5f * lines);
    }

    /**
     * Hint for a text field. It keeps its screen size when the phone text size is large,
     * so the hint stays whole instead of getting cut off.
     */
    public static void hint(TextView view, String text) {
        float scale = view.getResources().getConfiguration().fontScale;
        if (scale <= 1.0f) {
            view.setHint(text);
            return;
        }
        SpannableStringBuilder span = new SpannableStringBuilder(text);
        span.setSpan(new RelativeSizeSpan(1f / scale), 0, span.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setHint(span);
    }

    /**
     * Lets a short one-line label shrink when the space is small, so large text
     * is not cut off with an ellipsis. The label keeps its normal size when it fits.
     */
    public static void fit(TextView view, float minSp) {
        if (view == null) {
            return;
        }
        float scaled = view.getResources().getDisplayMetrics().scaledDensity;
        if (scaled <= 0f) {
            return;
        }
        int max = Math.round(view.getTextSize() / scaled);
        int min = Math.max(5, Math.round(minSp));
        if (max <= min) {
            return;
        }
        view.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    public static TextView text(Context context, CharSequence value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private static final String[] SMALL_WORDS = {
            "a", "an", "and", "as", "at", "by", "for", "from", "in", "into", "it", "my",
            "of", "on", "or", "the", "to", "with", "you"
    };

    private static final String[] ACRONYMS = {
            "NFL", "NBA", "NHL", "MLB", "MLS", "NWSL", "FIFA", "NCAA", "UFC", "WNBA", "F1",
            "TV", "US", "UK", "HD", "4K"
    };

    /**
     * Rewrites an ALL CAPS label in normal title case:
     * "POPULAR MOVIES · THE UNITED STATES" becomes "Popular Movies · The United States".
     * Text that already has lowercase letters, and known acronyms, stay as they are.
     */
    public static String titleCase(String value) {
        if (value == null) {
            return "";
        }
        String[] words = value.trim().split(" ");
        StringBuilder out = new StringBuilder();
        boolean newSegment = true;
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            boolean hasLetter = false;
            boolean allUpper = true;
            for (int i = 0; i < word.length(); i++) {
                char ch = word.charAt(i);
                if (Character.isLetter(ch)) {
                    hasLetter = true;
                    if (Character.isLowerCase(ch)) {
                        allUpper = false;
                    }
                }
            }
            if (!hasLetter) {
                out.append(word);
                newSegment = equalsAny(word, "\u00B7", "-", "\u2013", "\u2014", "|", "/", ":", "&");
                continue;
            }
            String lower = word.toLowerCase(Locale.US);
            boolean acronym = equalsAny(word, ACRONYMS) || (allUpper && word.length() <= 3 && !equalsAny(lower, SMALL_WORDS));
            if (!allUpper || acronym) {
                out.append(word);
            } else if (!newSegment && equalsAny(lower, SMALL_WORDS)) {
                out.append(lower);
            } else {
                out.append(capitalizeWord(lower));
            }
            newSegment = false;
        }
        return out.toString();
    }

    private static boolean equalsAny(String value, String... options) {
        for (String option : options) {
            if (option.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static String capitalizeWord(String lower) {
        for (int i = 0; i < lower.length(); i++) {
            if (Character.isLetter(lower.charAt(i))) {
                return lower.substring(0, i) + Character.toUpperCase(lower.charAt(i)) + lower.substring(i + 1);
            }
        }
        return lower;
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
