package com.airtv.launcher;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Pure-black OLED Night Clock screensaver.
 * Gently shifts clock position every minute to prevent burn-in (0% idle CPU).
 */
public final class IdleClockOverlay {

    private static final Locale RU = new Locale("ru", "RU");
    private static final int[][] SHIFT_OFFSETS = {
            {0, 0}, {-36, -20}, {36, -16}, {24, 24}, {-28, 22}, {0, -24}
    };

    private final FrameLayout root;
    private final LinearLayout clockBox;
    private final TextView timeTv;
    private final TextView dateTv;
    private int shiftIdx;

    public IdleClockOverlay(Context ctx, Runnable onWake) {
        root = new FrameLayout(ctx);
        root.setBackgroundColor(0xFF000000);
        root.setClickable(true);
        root.setFocusable(true);
        root.setVisibility(View.GONE);
        root.setOnClickListener(v -> onWake.run());

        clockBox = new LinearLayout(ctx);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        root.addView(clockBox, lp);

        timeTv = new TextView(ctx);
        timeTv.setTypeface(Ui.FONT_THIN);
        timeTv.setTextSize(108f);
        timeTv.setLetterSpacing(-0.03f);
        timeTv.setFontFeatureSettings("tnum");
        timeTv.setTextColor(0x99F5F5F7);
        clockBox.addView(timeTv);

        dateTv = new TextView(ctx);
        dateTv.setTypeface(Ui.FONT_REGULAR);
        dateTv.setTextSize(17f);
        dateTv.setTextColor(0x558B8F99);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(ctx, 4);
        clockBox.addView(dateTv, dlp);
    }

    public View getView() {
        return root;
    }

    public boolean isShowing() {
        return root.getVisibility() == View.VISIBLE;
    }

    public void show(boolean clock24h) {
        updateTime(clock24h);
        root.setAlpha(0f);
        root.setVisibility(View.VISIBLE);
        root.animate().alpha(1f).setDuration(600).setInterpolator(Ui.CINEMA_EASE).start();
    }

    public void hide() {
        if (root.getVisibility() == View.VISIBLE) {
            root.animate().cancel();
            root.setVisibility(View.GONE);
        }
    }

    public void updateTime(boolean clock24h) {
        Date now = new Date();
        timeTv.setText(new SimpleDateFormat(clock24h ? "HH:mm" : "h:mm a", RU).format(now));
        String d = new SimpleDateFormat("EEEE, d MMMM", RU).format(now);
        if (!d.isEmpty()) d = d.substring(0, 1).toUpperCase(RU) + d.substring(1);
        dateTv.setText(d);

        // Burn-in safe pixel shift once per minute
        int[] off = SHIFT_OFFSETS[shiftIdx % SHIFT_OFFSETS.length];
        shiftIdx++;
        clockBox.animate()
                .translationX(Ui.dpf(root.getContext(), off[0]))
                .translationY(Ui.dpf(root.getContext(), off[1]))
                .setDuration(700)
                .setInterpolator(Ui.CINEMA_EASE)
                .start();
    }
}
