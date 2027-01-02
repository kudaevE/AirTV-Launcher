package com.airtv.launcher;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Quiet borderless Settings gear control (inverts to matte off-white chip on focus)
 * with a tiny unobtrusive update indicator dot when a newer GitHub Release is available.
 */
public final class SettingsModule implements ModuleRegistry.TopModule {

    private View updateDot;
    private MainActivity hostRef;

    @Override
    public String getId() {
        return "settings";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return true;
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.hostRef = host;

        FrameLayout item = new FrameLayout(ctx);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 7), Ui.dp(ctx, 10), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView gear = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_GEAR, Ui.COLOR_TEXT_SECONDARY);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18));
        glp.gravity = Gravity.CENTER;
        item.addView(gear, glp);

        View dot = new View(ctx);
        dot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT_GREEN));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Ui.dp(ctx, 6), Ui.dp(ctx, 6));
        dlp.gravity = Gravity.TOP | Gravity.END;
        item.addView(dot, dlp);
        this.updateDot = dot;
        refreshBadge();

        item.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.06f);
            gear.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY);
        });
        item.setOnClickListener(v -> host.runWithPinCheck(ctx, item,
                () -> host.showOverlay(SettingsOverlay.build(ctx, host), item)));
        item.setOnLongClickListener(v -> {
            host.runWithPinCheck(ctx, item,
                    () -> host.showOverlay(ThemeOverlay.build(ctx, host), item));
            return true;
        });
        return item;
    }

    public void refreshBadge() {
        if (updateDot == null || hostRef == null) return;
        String avail = hostRef.getPrefs().getAvailableUpdateTag();
        boolean show = !avail.isEmpty() && SettingsBackup.isNewerVersion(avail, SettingsBackup.CURRENT_VERSION);
        updateDot.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onStart(MainActivity host) {
        this.hostRef = host;
        refreshBadge();
    }

    @Override
    public void onStop(MainActivity host) {}
}
