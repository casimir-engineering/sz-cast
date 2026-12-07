package com.intuition.szcast;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours and small view builders shared by the screens (no resources: everything is drawn in code). */
final class Ui {
    static final int BG = 0xFF0E1014, SURFACE = 0xFF181B21, SURFACE2 = 0xFF242831, LINE = 0xFF2E333D;
    static final int ACCENT = 0xFFFFB547, ON_ACCENT = 0xFF221600;
    static final int TEXT = 0xFFECEEF2, TEXT2 = 0xFF9AA3AF, GOOD = 0xFF4ADE80, DANGER = 0xFFFF7A7A;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static void window(Activity a) {
        a.getWindow().setStatusBarColor(BG);
        a.getWindow().setNavigationBarColor(BG);
        a.getWindow().getDecorView().setBackgroundColor(BG);
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Drawable pressable(Context c, int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(c, color, radiusDp),
                rounded(c, 0xFFFFFFFF, radiusDp));
    }

    /** A pill button. Primary is filled with the accent colour, the others are quiet. */
    static TextView button(Context c, String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setTypeface(MEDIUM);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(primary ? ON_ACCENT : TEXT);
        b.setBackground(pressable(c, primary ? ACCENT : SURFACE2, 24));
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout card(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(rounded(c, SURFACE, 24));
        int p = dp(c, 18);
        v.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 14);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView title(Context c, String t) {
        TextView v = text(c, t, 18, TEXT);
        v.setTypeface(MEDIUM);
        return v;
    }

    static TextView text(Context c, String t, float size, int color) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(0, 1.15f);
        return v;
    }

    static TextView note(Context c, String t) {
        TextView v = text(c, t, 14, TEXT2);
        v.setPadding(0, dp(c, 6), 0, dp(c, 4));
        return v;
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static LinearLayout.LayoutParams weight(Context c, int marginStartDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(c, marginStartDp));
        return lp;
    }

    static LinearLayout.LayoutParams topMargin(Context c, int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, dp);
        return lp;
    }
}
