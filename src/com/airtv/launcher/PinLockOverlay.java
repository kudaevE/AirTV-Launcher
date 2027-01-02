package com.airtv.launcher;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Hardened 4-arrow D-Pad Parental Lock overlay (e.g. ▲ ▲ ▼ ▶):
 * - Double-entry confirmation when setting a new PIN (prevents accidental lockout)
 * - Explicit "Disable lock" button instead of accidental bare OK wipe
 * - 15-second lockout cooldown after 5 wrong attempts (persisted in Prefs)
 * - Protects Settings, Themes, App actions, locked apps, Kids Mode exit, and optional VPN toggle
 */
public final class PinLockOverlay {

    private static final int MAX_FAILS = 5;
    private static final long LOCKOUT_MS = 15_000L;

    private PinLockOverlay() {}

    public static View buildVerify(Context ctx, MainActivity host, Runnable onUnlocked) {
        return buildInternal(ctx, host, false, onUnlocked);
    }

    public static View buildSetup(Context ctx, MainActivity host, Runnable onDone) {
        return buildInternal(ctx, host, true, onDone);
    }

    private static View buildInternal(Context ctx, MainActivity host, boolean setupMode, Runnable onSuccess) {
        Prefs prefs = host.getPrefs();
        final String expected = prefs.getParentalPin();
        final StringBuilder entered = new StringBuilder();
        final String[] firstPin = {null};
        final Handler main = new Handler(Looper.getMainLooper());

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xD8000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 28), Ui.dp(ctx, 24), Ui.dp(ctx, 28), Ui.dp(ctx, 22));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 440), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        Ui.GlyphView lockIcon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_LOCK, Ui.COLOR_ACCENT);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30));
        icLp.bottomMargin = Ui.dp(ctx, 10);
        panel.addView(lockIcon, icLp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(setupMode
                ? I18n.t("Задайте PIN из 4 стрелок", "Set 4-arrow PIN")
                : I18n.t("Введите PIN-код", "Enter PIN"));
        panel.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12.5f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setGravity(Gravity.CENTER);
        sub.setText(setupMode
                ? I18n.t("Нажмите 4 стрелки ▲ ▼ ◀ ▶ (потребуется повтор для проверки)",
                        "Press 4 arrows ▲ ▼ ◀ ▶ (you will confirm once more)")
                : I18n.t("Нажмите 4 стрелки пульта ▲ ▼ ◀ ▶", "Press your 4 remote arrows ▲ ▼ ◀ ▶"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Ui.dp(ctx, 5);
        sLp.bottomMargin = Ui.dp(ctx, 18);
        panel.addView(sub, sLp);

        // 4 arrow slot indicators
        LinearLayout slotsRow = new LinearLayout(ctx);
        slotsRow.setOrientation(LinearLayout.HORIZONTAL);
        slotsRow.setGravity(Gravity.CENTER);
        slotsRow.setFocusable(true);
        slotsRow.setFocusableInTouchMode(true);
        panel.addView(slotsRow);

        TextView[] slots = new TextView[4];
        for (int i = 0; i < 4; i++) {
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 18f);
            tv.setGravity(Gravity.CENTER);
            tv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(Ui.dpf(ctx, 11));
            bg.setColor(0xFF171920);
            bg.setStroke(Math.max(1, Ui.dp(ctx, 1)), 0x28FFFFFF);
            tv.setBackground(bg);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(ctx, 48), Ui.dp(ctx, 48));
            if (i > 0) slp.leftMargin = Ui.dp(ctx, 12);
            slotsRow.addView(tv, slp);
            slots[i] = tv;
        }

        if (setupMode && prefs.hasParentalPin()) {
            TextView disableHint = new TextView(ctx);
            disableHint.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(disableHint, 12.2f);
            disableHint.setTextColor(Ui.COLOR_ACCENT_AMBER);
            disableHint.setGravity(Gravity.CENTER);
            disableHint.setText(I18n.t("Удерживайте OK (или нажмите MENU) — отключить замок",
                    "Hold OK (or press MENU) to remove PIN lock"));
            LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dhLp.topMargin = Ui.dp(ctx, 16);
            panel.addView(disableHint, dhLp);
        }

        Runnable refreshSlots = () -> {
            for (int i = 0; i < 4; i++) {
                boolean filled = i < entered.length();
                GradientDrawable bg = (GradientDrawable) slots[i].getBackground();
                bg.setStroke(Math.max(1, Ui.dp(ctx, filled ? 1.6f : 1f)),
                        filled ? Ui.COLOR_ACCENT : 0x24FFFFFF);
                if (filled) {
                    slots[i].setText(setupMode ? arrowSymbol(entered.charAt(i)) : "●");
                } else {
                    slots[i].setText("");
                }
            }
        };

        Runnable shakeSlots = () -> slotsRow.animate().translationX(Ui.dpf(ctx, 10)).setDuration(60)
                .withEndAction(() -> slotsRow.animate().translationX(-Ui.dpf(ctx, 10)).setDuration(60)
                        .withEndAction(() -> slotsRow.animate().translationX(0f).setDuration(60).start())
                        .start()).start();

        Runnable updateLockoutText = new Runnable() {
            @Override
            public void run() {
                if (!backdrop.isAttachedToWindow()) return;
                long leftMs = prefs.getPinLockoutUntilMs() - System.currentTimeMillis();
                if (leftMs > 0L) {
                    int sec = (int) Math.ceil(leftMs / 1000.0);
                    sub.setTextColor(Ui.COLOR_ACCENT_AMBER);
                    sub.setText(I18n.t("Слишком много попыток — подождите ", "Too many attempts — wait ")
                            + sec + I18n.t(" сек", "s"));
                    main.postDelayed(this, 500L);
                } else {
                    sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
                    sub.setText(I18n.t("Нажмите 4 стрелки пульта ▲ ▼ ◀ ▶", "Press your 4 remote arrows ▲ ▼ ◀ ▶"));
                }
            }
        };
        if (!setupMode && prefs.getPinLockoutUntilMs() > System.currentTimeMillis()) {
            backdrop.post(updateLockoutText);
        }

        final boolean[] okLongCleared = {false};
        slotsRow.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;

            if (setupMode && prefs.hasParentalPin()) {
                if (keyCode == KeyEvent.KEYCODE_MENU
                        || ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                            && event.getRepeatCount() >= 4)) {
                    if (!okLongCleared[0]) {
                        okLongCleared[0] = true;
                        prefs.setParentalPin("");
                        prefs.setKidsMode(false);
                        Ui.playToggle(v, prefs, false);
                        Toast.makeText(ctx, I18n.t("Родительский замок отключён", "Parental lock disabled"),
                                Toast.LENGTH_SHORT).show();
                        if (onSuccess != null) onSuccess.run();
                    }
                    return true;
                }
            }

            if (!setupMode) {
                long leftMs = prefs.getPinLockoutUntilMs() - System.currentTimeMillis();
                if (leftMs > 0L) {
                    updateLockoutText.run();
                    return true;
                }
            }

            char ch = keyToArrowChar(keyCode);
            if (ch == 0) return false;
            Ui.playClick(v, prefs);
            entered.append(ch);
            refreshSlots.run();

            if (entered.length() == 4) {
                String code = entered.toString();
                if (setupMode) {
                    if (firstPin[0] == null) {
                        firstPin[0] = code;
                        entered.setLength(0);
                        title.setText(I18n.t("Повторите PIN ещё раз", "Confirm your PIN"));
                        sub.setText(I18n.t("Введите те же 4 стрелки для проверки", "Enter the same 4 arrows again"));
                        refreshSlots.run();
                    } else if (code.equals(firstPin[0])) {
                        prefs.setParentalPin(code);
                        prefs.setPinFailCount(0);
                        prefs.setPinLockoutUntilMs(0L);
                        Ui.playConfirm(v, prefs);
                        Toast.makeText(ctx, I18n.t("Замок установлен: ", "PIN saved: ") + formatArrows(code),
                                Toast.LENGTH_SHORT).show();
                        if (onSuccess != null) onSuccess.run();
                    } else {
                        firstPin[0] = null;
                        entered.setLength(0);
                        title.setText(I18n.t("Задайте PIN из 4 стрелок", "Set 4-arrow PIN"));
                        sub.setText(I18n.t("Комбинации не совпали — попробуйте заново", "PINs didn't match — try again"));
                        refreshSlots.run();
                        shakeSlots.run();
                    }
                } else if (code.equals(expected)) {
                    prefs.setPinFailCount(0);
                    prefs.setPinLockoutUntilMs(0L);
                    Ui.playConfirm(v, prefs);
                    if (onSuccess != null) onSuccess.run();
                } else {
                    entered.setLength(0);
                    refreshSlots.run();
                    shakeSlots.run();
                    int fails = prefs.getPinFailCount() + 1;
                    if (fails >= MAX_FAILS) {
                        prefs.setPinFailCount(0);
                        prefs.setPinLockoutUntilMs(System.currentTimeMillis() + LOCKOUT_MS);
                        updateLockoutText.run();
                    } else {
                        prefs.setPinFailCount(fails);
                        Toast.makeText(ctx, I18n.t("Неверный PIN (", "Wrong PIN (") + fails + "/" + MAX_FAILS + ")",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            }
            return true;
        });

        slotsRow.post(slotsRow::requestFocus);
        return backdrop;
    }

    public static String formatArrows(String pin) {
        if (pin == null || pin.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pin.length(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(arrowSymbol(pin.charAt(i)));
        }
        return sb.toString();
    }

    private static char keyToArrowChar(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return 'U';
            case KeyEvent.KEYCODE_DPAD_DOWN: return 'D';
            case KeyEvent.KEYCODE_DPAD_LEFT: return 'L';
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 'R';
            default: return 0;
        }
    }

    private static String arrowSymbol(char c) {
        switch (c) {
            case 'U': return "▲";
            case 'D': return "▼";
            case 'L': return "◀";
            case 'R': return "▶";
            default: return "●";
        }
    }
}
