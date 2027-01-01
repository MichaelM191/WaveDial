package com.michael.wavedial;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Every channel in a band as a column. Taller means more crowded. Tap one to pick it. */
final class SpectrumView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private int band = Channels.B5, mhz;
    private int[] chans = Channels.list(band);
    private List<Channels.Signal> air = new ArrayList<>();
    IntConsumer onPick;

    SpectrumView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
    }

    void set(int band, int mhz, List<Channels.Signal> air) {
        this.band = band; this.mhz = mhz; this.air = air;
        chans = Channels.list(band);
        setContentDescription("Channel picker, " + Channels.bandName(band) + ", " + mhz + " megahertz selected");
        requestLayout();
        invalidate();
    }

    private float column() { return Math.max(48 * dp, getMinimumWidth() / (float) chans.length); }

    /** Left edge of the chosen channel, or -1. */
    int selectedX() {
        for (int i = 0; i < chans.length; i++) if (Channels.freq(band, chans[i]) == mhz) return (int) (i * column());
        return -1;
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension((int) (column() * chans.length), (int) (150 * dp));
    }

    @Override protected void onDraw(Canvas c) {
        float col = column(), base = getHeight() - 34 * dp, top = 12 * dp;
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < chans.length; i++) {
            int f = Channels.freq(band, chans[i]);
            boolean on = f == mhz;
            float x = i * col;
            // Log scale: silent is 0, a strong network right on this channel is about 1.
            double load = Math.min(1, Math.log10(1 + Channels.crowding(f, air)) / 3);
            float y = base - Math.max(4 * dp, (float) load * (base - top));
            if (on) {
                paint.setColor(0xFF2A2F36);
                c.drawRoundRect(x + 2 * dp, 2 * dp, x + col - 2 * dp, getHeight() - 2 * dp, 8 * dp, 8 * dp, paint);
            }
            paint.setColor(on ? Ui.AMBER : Channels.radar(f) ? 0xFF3A4656 : 0xFF66809C);
            c.drawRoundRect(x + col * .3f, y, x + col * .7f, base, 3 * dp, 3 * dp, paint);
            paint.setColor(on ? Ui.AMBER : Ui.TEXT);
            paint.setTextSize(14 * dp);
            paint.setFakeBoldText(on);
            c.drawText(String.valueOf(chans[i]), x + col / 2, getHeight() - 12 * dp, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            int i = (int) (e.getX() / column());
            if (i >= 0 && i < chans.length) pick(i);
            performClick();
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() { return super.performClick(); }

    private void pick(int i) { if (onPick != null) onPick.accept(Channels.freq(band, chans[i])); }

    // Screen readers step through channels with the volume keys or a swipe.
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n) {
        super.onInitializeAccessibilityNodeInfo(n);
        n.setClassName("android.widget.SeekBar");
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int a, Bundle b) {
        int step = a == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : a == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
        if (step == 0) return super.performAccessibilityAction(a, b);
        for (int i = 0; i < chans.length; i++) if (Channels.freq(band, chans[i]) == mhz) {
            if (i + step >= 0 && i + step < chans.length) pick(i + step);
            return true;
        }
        pick(0);
        return true;
    }
}
