package com.streamfinder.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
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
