package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Modular HDMI / TV Inputs top-bar widget using native Android TvInputManager.
 * Automatically hides itself on devices without passthrough TV inputs (0 overhead).
 */
public final class InputsModule implements ModuleRegistry.TopModule {

    private View pillView;
    private Ui.GlyphView iconView;
    private boolean focused;
    private List<TvInputInfo> cachedInputs = new ArrayList<>();

    @Override
    public String getId() {
        return "inputs";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowInputs();
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        cachedInputs = queryPassthroughInputs(ctx);

        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 11), Ui.dp(ctx, 7), Ui.dp(ctx, 12), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView icon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_INPUT, Ui.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 17), Ui.dp(ctx, 17));
        ilp.rightMargin = Ui.dp(ctx, 6);
        item.addView(icon, ilp);

        TextView label = new TextView(ctx);
        label.setTypeface(Ui.FONT_MEDIUM);
        label.setTextSize(13f);
        label.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_SECONDARY));
        label.setDuplicateParentStateEnabled(true);
        label.setSingleLine(true);
        label.setText("HDMI");
        item.addView(label);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            icon.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY);
        });
        item.setOnClickListener(v -> openInputsOverlay(ctx, host, item));

        // Hide automatically on TV boxes without hardware HDMI inputs
        item.setVisibility(cachedInputs.isEmpty() ? View.GONE : View.VISIBLE);

        this.pillView = item;
        this.iconView = icon;
        return item;
    }

    @Override
    public void onStart(MainActivity host) {
        refreshInputs(host);
    }

    @Override
    public void onResume(MainActivity host) {
        refreshInputs(host);
    }

    @Override
    public void onStop(MainActivity host) {}

    private void refreshInputs(Context ctx) {
        cachedInputs = queryPassthroughInputs(ctx);
        if (pillView != null) {
            pillView.setVisibility(cachedInputs.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    public static List<TvInputInfo> queryPassthroughInputs(Context ctx) {
        List<TvInputInfo> out = new ArrayList<>();
        try {
            TvInputManager tim = (TvInputManager) ctx.getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return out;
            List<TvInputInfo> all = tim.getTvInputList();
            if (all == null) return out;
            for (TvInputInfo info : all) {
                if (info == null || info.isHidden(ctx)) continue;
                if (info.isPassthroughInput()) {
                    out.add(info);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void openInputsOverlay(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(buildInputsOverlay(ctx, host), returnFocus);
    }

    private View buildInputsOverlay(Context ctx, MainActivity host) {
        List<TvInputInfo> inputs = queryPassthroughInputs(ctx);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 18));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 440), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Входы ТВ (HDMI / AV)", "TV Inputs (HDMI / AV)"));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = Ui.dp(ctx, 14);
        panel.addView(title, tLp);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.min(Ui.dp(ctx, 340), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 150))));

        TvInputManager tim = null;
        try { tim = (TvInputManager) ctx.getSystemService(Context.TV_INPUT_SERVICE); } catch (Exception ignored) {}
        Prefs prefs = host.getPrefs();

        View firstFocus = null;
        if (inputs.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setTextColor(Ui.COLOR_TEXT_SECONDARY);
            Ui.setTextSizeU(empty, 14f);
            empty.setText(I18n.t("Аппаратные HDMI/AV входы не найдены", "No hardware HDMI/AV inputs detected"));
            list.addView(empty);
        } else {
            for (int i = 0; i < inputs.size(); i++) {
                TvInputInfo info = inputs.get(i);
                CharSequence custom = info.loadCustomLabel(ctx);
                CharSequence lbl = (custom != null && custom.length() > 0) ? custom : info.loadLabel(ctx);
                String name = lbl != null ? lbl.toString() : info.getId();
                String stateLabel = "";
                if (tim != null) {
                    try {
                        int st = tim.getInputState(info.getId());
                        if (st == TvInputManager.INPUT_STATE_CONNECTED) {
                            stateLabel = I18n.t(" · Подключено", " · Connected");
                        } else if (st == TvInputManager.INPUT_STATE_CONNECTED_STANDBY) {
                            stateLabel = I18n.t(" · Ожидание", " · Standby");
                        }
                    } catch (Exception ignored) {}
                }
                boolean pinned = prefs.isHdmiPinned(info.getId());
                String sub = inputTypeLabel(info.getType()) + stateLabel + (pinned ? I18n.t("  ★", "  ★") : "");

                View row = makeRow(ctx, i > 0, name, sub, () -> {
                    host.dismissOverlay();
                    switchToInput(ctx, info);
                }, () -> {
                    boolean nowPinned = prefs.togglePinnedHdmi(info.getId(), name);
                    Toast.makeText(ctx, nowPinned
                            ? I18n.t("Вход закреплён на главном экране: ", "Input pinned to Home: ") + name
                            : I18n.t("Вход убран с главного экрана: ", "Input unpinned from Home: ") + name,
                            Toast.LENGTH_SHORT).show();
                    host.rebuildAppSections(null);
                    host.showOverlay(buildInputsOverlay(ctx, host), null);
                });
                list.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                if (firstFocus == null) firstFocus = row;
            }
            TextView tip = new TextView(ctx);
            tip.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(tip, 11.5f);
            tip.setTextColor(Ui.COLOR_TEXT_MUTED);
            tip.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 6));
            tip.setText(I18n.t("Долгий OK — закрепить вход на главном экране (например, PS5 / HDMI 1)",
                    "Hold OK — pin input to Home screen (e.g. PS5 / HDMI 1)"));
            list.addView(tip);
        }

        View close = makeRow(ctx, !inputs.isEmpty(), I18n.t("Закрыть", "Close"), "", host::dismissOverlay, null);
        list.addView(close, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (firstFocus == null) firstFocus = close;
        firstFocus.post(firstFocus::requestFocus);
        return backdrop;
    }

    public void switchToInputId(Context ctx, String inputId) {
        if (inputId == null || inputId.isEmpty()) return;
        try {
            Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(ctx, I18n.t("Не удалось переключить вход", "Could not switch input"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void switchToInput(Context ctx, TvInputInfo info) {
        switchToInputId(ctx, info.getId());
    }

    private String inputTypeLabel(int type) {
        switch (type) {
            case TvInputInfo.TYPE_HDMI: return "HDMI";
            case TvInputInfo.TYPE_COMPOSITE: return I18n.t("AV / Композитный", "AV / Composite");
            case TvInputInfo.TYPE_COMPONENT: return I18n.t("Компонентный", "Component");
            case TvInputInfo.TYPE_TUNER: return I18n.t("ТВ-тюнер", "TV Tuner");
            case TvInputInfo.TYPE_DISPLAY_PORT: return "DisplayPort";
            case TvInputInfo.TYPE_VGA: return "VGA";
            default: return I18n.t("Вход", "Input");
        }
    }

    private View makeRow(Context ctx, boolean divider, String title, String sub, Runnable action, Runnable longAction) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (divider) Ui.addHairlineDivider(ctx, wrap);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setLongClickable(longAction != null);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 11), Ui.dp(ctx, 14), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14.5f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 12.5f);
            s.setTextColor(Ui.createInvertedSubtextColors());
            s.setDuplicateParentStateEnabled(true);
            s.setText(sub);
            row.addView(s);
        }
        row.setOnClickListener(v -> action.run());
        if (longAction != null) {
            row.setOnLongClickListener(v -> {
                longAction.run();
                return true;
            });
        }
        wrap.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return wrap;
    }
}
