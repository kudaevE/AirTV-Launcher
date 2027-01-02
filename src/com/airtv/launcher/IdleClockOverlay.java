package com.airtv.launcher;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Pure-black OLED Night Clock screensaver with burn-in-safe pixel shift
 * and quiet Now Playing track line while music is active (0% idle CPU when hidden).
 */
public final class IdleClockOverlay {

    private static final int[][] SHIFT_OFFSETS = {
            {0, 0}, {-84, -48}, {84, -42}, {68, 52}, {-76, 48}, {0, -56}
    };

    private final FrameLayout root;
    private final LinearLayout clockBox;
    private final TextView timeTv;
    private final TextView dateTv;
    private final TextView trackTv;
    private final MediaControlHub.Listener musicListener = this::bindMusicState;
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
        Ui.setTextSizeU(timeTv, 108f);
        timeTv.setLetterSpacing(-0.03f);
        timeTv.setFontFeatureSettings("tnum");
        timeTv.setTextColor(0x99F5F5F7);
        clockBox.addView(timeTv);

        dateTv = new TextView(ctx);
        dateTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(dateTv, 17f);
        dateTv.setTextColor(0x558B8F99);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(ctx, 4);
        clockBox.addView(dateTv, dlp);

        trackTv = new TextView(ctx);
        trackTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(trackTv, 14.5f);
        trackTv.setTextColor(0x78E5E7EB);
        trackTv.setSingleLine(true);
        trackTv.setEllipsize(TextUtils.TruncateAt.END);
        trackTv.setMaxWidth(Ui.dp(ctx, 560));
        trackTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(ctx, 18);
        clockBox.addView(trackTv, tlp);
    }

    public View getView() {
        return root;
    }

    public boolean isShowing() {
        return root.getVisibility() == View.VISIBLE;
    }

    public void show(boolean clock24h) {
        updateTime(clock24h);
        bindMusicState(MediaControlHub.get().getState());
        MediaControlHub.get().addListener(musicListener);
        root.setAlpha(0f);
        root.setVisibility(View.VISIBLE);
        root.requestFocus();
        root.animate().alpha(1f).setDuration(600).setInterpolator(Ui.CINEMA_EASE).start();
    }

    public void hide() {
        MediaControlHub.get().removeListener(musicListener);
        if (root.getVisibility() == View.VISIBLE) {
            root.animate().cancel();
            root.setVisibility(View.GONE);
        }
    }

    private void bindMusicState(MediaControlHub.TrackState st) {
        if (st == null || !st.active || st.title.isEmpty()) {
            trackTv.setVisibility(View.GONE);
            return;
        }
        String icon = st.playing ? "♪  " : "❚❚  ";
        String line = st.artist.isEmpty() ? (icon + st.title) : (icon + st.title + "  ·  " + st.artist);
        trackTv.setText(line);
        trackTv.setVisibility(View.VISIBLE);
    }

    public void updateTime(boolean clock24h) {
        Locale loc = I18n.locale();
        Date now = new Date();
        timeTv.setText(new SimpleDateFormat(clock24h ? "HH:mm" : "h:mm a", loc).format(now));
        String d = new SimpleDateFormat("EEEE, d MMMM", loc).format(now);
        if (!d.isEmpty()) d = d.substring(0, 1).toUpperCase(loc) + d.substring(1);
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
