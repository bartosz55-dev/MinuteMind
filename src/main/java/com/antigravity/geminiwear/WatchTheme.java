package com.antigravity.geminiwear;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

enum WatchTheme {
    AMBER("Bursztyn", 0xFFFFDAA8, 0xFF34203A),
    ICE("Lód", 0xFFB7E5FF, 0xFF152A49),
    MINT("Mięta", 0xFFB3F4DB, 0xFF153748),
    LILAC("Lawenda", 0xFFE0CCFF, 0xFF2C2450);

    final String label;
    final int accent;
    private final int glow;

    WatchTheme(String label, int accent, int glow) {
        this.label = label;
        this.accent = accent;
        this.glow = glow;
    }

    static WatchTheme load(Context context) {
        String saved = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getString("theme", AMBER.name());
        try {
            return valueOf(saved);
        } catch (IllegalArgumentException ignored) {
            return AMBER;
        }
    }

    void save(Context context) {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme", name()).apply();
    }

    Drawable backdrop(Context context) {
        GradientDrawable surface = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{glow, 0xFF080B13, Color.BLACK});
        surface.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        surface.setGradientCenter(0.69f, 0.26f);
        surface.setGradientRadius(dp(context, 180));
        return surface;
    }

    void stylePrimary(View button) {
        Context context = button.getContext();
        GradientDrawable glass = gradient(accent, mix(accent, glow, 0.22f));
        glass.setCornerRadius(dp(context, 28));
        glass.setStroke(dp(context, 1), 0xBFFFFFFF);
        setSurface(button, new RippleDrawable(ColorStateList.valueOf(0x33080B13), glass, null));
    }

    Drawable swatch(Context context) {
        GradientDrawable dot = gradient(accent, mix(accent, glow, 0.33f));
        dot.setShape(GradientDrawable.OVAL);
        dot.setBounds(0, 0, dp(context, 20), dp(context, 20));
        return dot;
    }

    Drawable selection(Context context) {
        GradientDrawable glass = gradient(mix(accent, glow, 0.68f), mix(accent, 0xFF11141D, 0.88f));
        glass.setCornerRadius(dp(context, 16));
        glass.setStroke(dp(context, 1), accent);
        return glass;
    }

    void styleUserBubble(View bubble) {
        GradientDrawable glass = gradient(mix(accent, glow, 0.65f), mix(accent, 0xFF0C111C, 0.79f));
        int radius = dp(bubble.getContext(), 16);
        int tail = dp(bubble.getContext(), 5);
        glass.setCornerRadii(new float[]{radius, radius, tail, tail, radius, radius, radius, radius});
        glass.setStroke(dp(bubble.getContext(), 1), mix(accent, glow, 0.44f));
        setSurface(bubble, glass);
    }

    static void setSurface(View view, Drawable surface) {
        int left = view.getPaddingLeft();
        int top = view.getPaddingTop();
        int right = view.getPaddingRight();
        int bottom = view.getPaddingBottom();
        view.setBackground(surface);
        view.setPadding(left, top, right, bottom);
    }

    private static GradientDrawable gradient(int start, int end) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
    }

    private static int mix(int first, int second, float weight) {
        return Color.rgb(
                Math.round(Color.red(first) * (1 - weight) + Color.red(second) * weight),
                Math.round(Color.green(first) * (1 - weight) + Color.green(second) * weight),
                Math.round(Color.blue(first) * (1 - weight) + Color.blue(second) * weight));
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }
}
