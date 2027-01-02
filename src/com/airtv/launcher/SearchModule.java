package com.airtv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Quiet Voice & Instant App Search module for the top rail (0% CPU when idle):
 * - Triggers native Android TV Voice Search (RecognizerIntent / Google Assistant)
 * - Instant live filter across all installed TV apps (ideal for 30+ app libraries)
 * - 1-click handoff of spoken/typed movie queries to YouTube / SmartTube / Google TV Search
 */
public final class SearchModule implements ModuleRegistry.TopModule {

    private Ui.GlyphView iconView;
    private View pillView;

    @Override
    public String getId() {
        return "search";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowSearch();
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

        Ui.GlyphView icon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_SEARCH, Ui.COLOR_TEXT_SECONDARY);
        item.addView(icon, new LinearLayout.LayoutParams(Ui.dp(ctx, 17), Ui.dp(ctx, 17)));

        item.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.06f);
            icon.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY);
        });
        item.setOnClickListener(v -> openSearchOverlay(ctx, host, item, ""));
        item.setOnLongClickListener(v -> {
            launchVoiceSearch(host);
            return true;
        });

        this.iconView = icon;
        this.pillView = item;
        return item;
    }

    @Override
    public void onStart(MainActivity host) {}

    @Override
    public void onStop(MainActivity host) {}

    public void launchVoiceSearch(MainActivity host) {
        try {
            Intent speech = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE, I18n.isRu() ? "ru-RU" : "en-US");
            speech.putExtra(RecognizerIntent.EXTRA_PROMPT,
                    I18n.t("Скажите название фильма или приложения", "Say a movie or app name"));
            host.startActivityForResult(speech, MainActivity.REQ_VOICE_SEARCH);
            return;
        } catch (Exception ignored) {}

        // Fallback to native Android TV / Google Assistant global search
        try {
            Intent assist = new Intent(Intent.ACTION_ASSIST);
            assist.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(assist);
            return;
        } catch (Exception ignored) {}

        openSearchOverlay(host, host, pillView, "");
    }

    public void handleVoiceResult(MainActivity host, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) return;
        ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (matches == null || matches.isEmpty()) return;
        String spoken = matches.get(0);
        if (spoken == null || spoken.trim().isEmpty()) return;
        String q = spoken.trim();

        // Direct exact app name match -> launch instantly!
        String lowQ = q.toLowerCase(Locale.ROOT);
        for (AppModel a : host.getAppRepository().getCachedApps()) {
            if (a.label.toLowerCase(Locale.ROOT).equals(lowQ)) {
                host.onTileClick(a, pillView);
                return;
            }
        }
        openSearchOverlay(host, host, pillView, q);
    }

    public void openSearchOverlay(Context ctx, MainActivity host, View returnFocus, String initialQuery) {
        host.showOverlay(buildSearchOverlay(ctx, host, initialQuery), returnFocus);
    }

    private View buildSearchOverlay(Context ctx, MainActivity host, String initialQuery) {
        Prefs prefs = host.getPrefs();
        List<AppModel> allApps = host.getAppRepository().getCachedApps();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xD2000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 20), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 560), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int panelH = Math.min(Ui.dp(ctx, 440), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 64));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Поиск приложений и видео", "Search apps & video"));
        panel.addView(title);

        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = Ui.dp(ctx, 12);
        trLp.bottomMargin = Ui.dp(ctx, 12);
        panel.addView(topRow, trLp);

        View voiceBtn = makeChipBtn(ctx, I18n.t("🎙 Голос", "🎙 Voice"), () -> {
            Ui.playConfirm(panel, prefs);
            host.dismissOverlay();
            launchVoiceSearch(host);
        });
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vLp.rightMargin = Ui.dp(ctx, 10);
        topRow.addView(voiceBtn, vLp);

        EditText input = new EditText(ctx);
        input.setHint(I18n.t("Название приложения или фильма...", "App or movie name..."));
        input.setHintTextColor(Ui.COLOR_TEXT_MUTED);
        input.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        input.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(input, 14.5f);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(Ui.createPanelBackground(ctx, 10));
        input.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 10));
        if (initialQuery != null && !initialQuery.isEmpty()) {
            input.setText(initialQuery);
            input.setSelection(initialQuery.length());
        }
        topRow.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        Runnable populate = () -> {
            list.removeAllViews();
            String q = input.getText() != null ? input.getText().toString().trim() : "";
            String low = q.toLowerCase(Locale.ROOT);

            int matched = 0;
            for (AppModel a : allApps) {
                if (prefs.getHiddenPackages().contains(a.packageName)) continue;
                if (low.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(low)
                        || a.packageName.toLowerCase(Locale.ROOT).contains(low)) {
                    addResultRow(ctx, list, matched > 0, a.label, a.packageName, () -> {
                        host.dismissOverlay();
                        host.onTileClick(a, pillView);
                    });
                    matched++;
                    if (matched >= 14) break;
                }
            }

            if (!q.isEmpty()) {
                addResultRow(ctx, list, matched > 0,
                        I18n.t("Искать «" + q + "» на YouTube / SmartTube", "Search \"" + q + "\" on YouTube / SmartTube"),
                        I18n.t("Откроет поиск видео", "Opens video search"), () -> {
                            host.dismissOverlay();
                            openVideoSearch(ctx, q);
                        });
                if (prefs.hasYandexToken()) {
                    addResultRow(ctx, list, true,
                            I18n.t("Искать «" + q + "» в Яндекс Музыке", "Search \"" + q + "\" in Yandex Music"),
                            I18n.t("Запустит трек напрямую", "Direct native playback"), () -> {
                                Toast.makeText(ctx, I18n.t("Ищем в Яндекс Музыке...", "Searching Yandex Music..."),
                                        Toast.LENGTH_SHORT).show();
                                new Thread(() -> {
                                    List<YandexMusicApi.TrackItem> tr = YandexMusicApi.searchTracks(prefs.getYandexToken(), q);
                                    host.runOnUiThread(() -> {
                                        if (!tr.isEmpty()) {
                                            AirAudioService.playYandexTrackList(ctx, q, tr, 0);
                                            host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                                        } else {
                                            Toast.makeText(ctx, I18n.t("Треки не найдены", "No tracks found"),
                                                    Toast.LENGTH_SHORT).show();
                                        }
                                    });
                                }, "airtv-vsearch-ym").start();
                            });
                }
            }
        };

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
                return true;
            }
            return false;
        });

        populate.run();
        if (initialQuery != null && !initialQuery.isEmpty() && list.getChildCount() > 0) {
            list.getChildAt(0).post(() -> list.getChildAt(0).requestFocus());
        } else {
            voiceBtn.post(voiceBtn::requestFocus);
        }
        return backdrop;
    }

    private void openVideoSearch(Context ctx, String query) {
        try {
            String enc = URLEncoder.encode(query, "UTF-8");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + enc));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Exception ignored) {}
        try {
            Intent s = new Intent(Intent.ACTION_SEARCH);
            s.putExtra("query", query);
            s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(s);
        } catch (Exception e) {
            Toast.makeText(ctx, I18n.t("Нет приложения для видеопоиска", "No video search app found"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private View makeChipBtn(Context ctx, String text, Runnable action) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 13.5f);
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        tv.setBackground(Ui.createRowItemBackground(ctx, 10));
        tv.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 10));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        tv.setText(text);
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    private void addResultRow(Context ctx, LinearLayout parent, boolean divider, String title, String sub, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t);

        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 11.5f);
            s.setTextColor(Ui.createInvertedSubtextColors());
            s.setDuplicateParentStateEnabled(true);
            s.setText(sub);
            row.addView(s);
        }
        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
}
