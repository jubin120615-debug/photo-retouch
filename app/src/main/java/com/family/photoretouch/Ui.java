package com.family.photoretouch;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

/** 밝은 화면(시안 1) 공통 색과 작은 화면 부품들 */
final class Ui {
    static final int ACCENT = 0xFF2F6FED;
    static final int ACCENT_SOFT = 0xFFE8F0FE;
    static final int TEXT = 0xFF1F2328;
    static final int SUB = 0xFF6B7280;
    static final int LINE = 0xFFE5E7EB;
    static final int SOFT = 0xFFF3F4F6;
    static final int WHITE = 0xFFFFFFFF;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static GradientDrawable round(int fill, float radius, int stroke, int strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (strokeWidth > 0) d.setStroke(strokeWidth, stroke);
        return d;
    }

    static GradientDrawable oval(int fill, int stroke, int strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (strokeWidth > 0) d.setStroke(strokeWidth, stroke);
        return d;
    }

    static TextView chip(Context c, String label) {
        TextView t = text(c, label, 14, TEXT, false);
        t.setGravity(Gravity.CENTER);
        int h = dp(c, 14), v = dp(c, 7);
        t.setPadding(h, v, h, v);
        setChip(t, false);
        return t;
    }

    static void setChip(TextView t, boolean selected) {
        Context c = t.getContext();
        t.setBackground(round(selected ? ACCENT_SOFT : SOFT, dp(c, 18),
                ACCENT, selected ? dp(c, 1) : 0));
        t.setTextColor(selected ? ACCENT : TEXT);
    }

    static SeekBar slider(Context c) {
        SeekBar s = new SeekBar(c);
        s.setProgressTintList(ColorStateList.valueOf(ACCENT));
        s.setThumbTintList(ColorStateList.valueOf(ACCENT));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFD1D5DB));
        return s;
    }

    static void lightBars(Activity a) {
        a.getWindow().setStatusBarColor(WHITE);
        a.getWindow().setNavigationBarColor(WHITE);
        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        a.getWindow().getDecorView().setSystemUiVisibility(flags);
    }
}
