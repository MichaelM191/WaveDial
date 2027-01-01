package com.michael.wavedial;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared look: colours, text and buttons. */
final class Ui {
    static final int BG = 0xFF10151C, PANEL = 0xFF1A212B, LINE = 0xFF344050, TEXT = 0xFFE9EEF4,
            SOFT = 0xFFA3B1C1, AMBER = 0xFFFFB547, RED = 0xFFFF8A7A;

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable box(Context c, int fill, int line) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, 10));
        if (line != 0) d.setStroke(dp(c, 1), line);
        return d;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView button(Context c, String s, View.OnClickListener l) {
        TextView t = text(c, s, 16, TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 48));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setOnClickListener(l);
        t.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo n) {
                super.onInitializeAccessibilityNodeInfo(v, n);
                n.setClassName("android.widget.Button");
            }
        });
        paint(t, false);
        return t;
    }

    static void paint(TextView b, boolean strong) {
        Context c = b.getContext();
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),
                box(c, strong ? AMBER : PANEL, strong ? 0 : LINE), null));
        b.setTextColor(strong ? BG : TEXT);
        b.setSelected(strong);
    }

    static EditText field(Context c, String hint, String value) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(16);
        e.setTextColor(TEXT);
        e.setHintTextColor(SOFT);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setMinHeight(dp(c, 48));
        e.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        e.setBackground(box(c, PANEL, LINE));
        return e;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c, View... views) {
        LinearLayout l = new LinearLayout(c);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) p.leftMargin = dp(c, 8);
            l.addView(views[i], p);
        }
        return l;
    }

    static void add(LinearLayout parent, View v, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(parent.getContext(), topDp);
        parent.addView(v, p);
    }
}
