package com.airtv.launcher;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Sleek TV QR-Code sheet that launches WebConfigServer on demand and stops it instantly on dismiss.
 */
public final class WebConfigOverlay {

    private static WebConfigServer activeServer;

    private WebConfigOverlay() {}

    public static void stopIfRunning() {
        WebConfigServer s = activeServer;
        activeServer = null;
        if (s != null) s.stop();
    }

    public static View build(Context ctx, MainActivity host) {
        stopIfRunning();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 26), Ui.dp(ctx, 22), Ui.dp(ctx, 26), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 620), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(body);

        TextView statusTv = new TextView(ctx);
        statusTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(statusTv, 12.5f);
        statusTv.setTextColor(Ui.COLOR_ACCENT);
        statusTv.setText(I18n.t("● Сервер запущен — ожидание телефона...", "● Server live — waiting for phone..."));

        WebConfigServer server = new WebConfigServer(host, ip ->
                statusTv.setText(I18n.t("● Телефон подключён (", "● Phone connected (") + ip + ")"));
        String url = server.start();
        activeServer = server;

        int qrSize = Ui.dp(ctx, 186);
        QrCodeView qrView = new QrCodeView(ctx, url.isEmpty() ? "http://localhost:8765" : url);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(qrSize, qrSize);
        qLp.rightMargin = Ui.dp(ctx, 24);
        body.addView(qrView, qLp);

        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.VERTICAL);
        body.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 20f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Настройка с телефона", "Phone Wi-Fi setup"));
        info.addView(title);

        TextView desc = new TextView(ctx);
        desc.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(desc, 13f);
        desc.setLineSpacing(Ui.dpf(ctx, 3), 1f);
        desc.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        desc.setText(I18n.t(
                "Отсканируйте QR-код камерой телефона в той же Wi-Fi сети.\nУстанавливайте APK-файлы по Wi-Fi, подключайте Яндекс Музыку, загружайте обои и меняйте темы со смартфона.",
                "Scan with your phone on the same Wi-Fi network.\nSideload APK files over Wi-Fi, connect Yandex Music, upload wallpapers, and tweak themes straight from your phone."));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = Ui.dp(ctx, 8);
        dLp.bottomMargin = Ui.dp(ctx, 12);
        info.addView(desc, dLp);

        TextView urlTv = new TextView(ctx);
        urlTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(urlTv, 13.5f);
        urlTv.setFontFeatureSettings("tnum");
        urlTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        urlTv.setText(url.isEmpty() ? I18n.t("Нет Wi-Fi подключения", "No Wi-Fi connection") : url);
        info.addView(urlTv);

        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Ui.dp(ctx, 8);
        info.addView(statusTv, stLp);

        if (host.getVpnModule() != null && host.getVpnModule().isVpnActive()) {
            TextView vpnHint = new TextView(ctx);
            vpnHint.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(vpnHint, 11.5f);
            vpnHint.setTextColor(Ui.COLOR_ACCENT_AMBER);
            vpnHint.setText(I18n.t(
                    "VPN активен — если страница не открывается, временно выключите VPN на ТВ",
                    "VPN is active — temporarily disable VPN on TV if phone cannot connect"));
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            vLp.topMargin = Ui.dp(ctx, 6);
            info.addView(vpnHint, vLp);
        }

        TextView closeBtn = new TextView(ctx);
        closeBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(closeBtn, 14f);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        closeBtn.setBackground(Ui.createRowItemBackground(ctx, 10));
        closeBtn.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 10), Ui.dp(ctx, 18), Ui.dp(ctx, 10));
        closeBtn.setFocusable(true);
        closeBtn.setFocusableInTouchMode(true);
        closeBtn.setClickable(true);
        closeBtn.setText(I18n.t("Готово — остановить сервер", "Done — stop server"));
        closeBtn.setOnClickListener(v -> host.dismissOverlay());
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = Ui.dp(ctx, 18);
        panel.addView(closeBtn, cbLp);

        closeBtn.post(closeBtn::requestFocus);
        return backdrop;
    }
}
