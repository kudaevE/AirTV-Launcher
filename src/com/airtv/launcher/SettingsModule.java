package com.airtv.launcher;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

/**
 * Quiet borderless Settings gear control (inverts to matte off-white chip on focus).
 */
public final class SettingsModule implements ModuleRegistry.TopModule {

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
        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 7), Ui.dp(ctx, 10), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView gear = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_GEAR, Ui.COLOR_TEXT_SECONDARY);
        item.addView(gear, new LinearLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18)));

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

    @Override
    public void onStart(MainActivity host) {}

    @Override
    public void onStop(MainActivity host) {}
}
