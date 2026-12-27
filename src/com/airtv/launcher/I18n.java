package com.airtv.launcher;

import java.util.Locale;

/**
 * Ultra-lightweight zero-bloat RU / EN localization helper.
 */
public final class I18n {

    private static volatile boolean russian = true;

    private I18n() {}

    public static void apply(Prefs prefs) {
        int mode = prefs != null ? prefs.getLangMode() : 0;
        if (mode == 1) {
            russian = true;
        } else if (mode == 2) {
            russian = false;
        } else {
            String lang = Locale.getDefault().getLanguage().toLowerCase(Locale.US);
            russian = lang.equals("ru") || lang.equals("be") || lang.equals("kk") || lang.equals("uk");
        }
    }

    public static boolean isRu() {
        return russian;
    }

    public static Locale locale() {
        return russian ? new Locale("ru", "RU") : Locale.US;
    }

    public static String t(String ru, String en) {
        return russian ? ru : en;
    }
}
