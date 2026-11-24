package com.kozlu.printdriver;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

/** Ayar ekranında değiştirilen değerlerin anlık görüntüsü. */
final class PrinterSettings {

    static final String KEY_HOST = "host";
    static final String KEY_PORT = "port";
    static final String KEY_PAPER_LENGTH = "paper_length";
    static final String KEY_DARKNESS = "darkness";
    static final String KEY_CUT = "cut";
    static final String KEY_RUN_IN_BACKGROUND = "run_in_background";

    final String host;
    final int port;
    final int paperLengthMm;
    /** Bu parlaklığın altındaki noktalar siyah basılır (0-255). */
    final int blackThreshold;
    final boolean cut;
    final boolean runInBackground;

    private PrinterSettings(String host, int port, int paperLengthMm, int blackThreshold,
            boolean cut, boolean runInBackground) {
        this.host = host;
        this.port = port;
        this.paperLengthMm = paperLengthMm;
        this.blackThreshold = blackThreshold;
        this.cut = cut;
        this.runInBackground = runInBackground;
    }

    static PrinterSettings load(Context context) {
        // Varsayılanlar preferences.xml içinde; servis ayar ekranından önce çalışabilir.
        PreferenceManager.setDefaultValues(context, R.xml.preferences, true);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return new PrinterSettings(
                prefs.getString(KEY_HOST, ""),
                Integer.parseInt(prefs.getString(KEY_PORT, "9100")),
                Integer.parseInt(prefs.getString(KEY_PAPER_LENGTH, "297")),
                Integer.parseInt(prefs.getString(KEY_DARKNESS, "128")),
                prefs.getBoolean(KEY_CUT, true),
                prefs.getBoolean(KEY_RUN_IN_BACKGROUND, true));
    }

    static boolean isValidHost(String value) {
        if (value.matches("[0-9.]+")) {
            // Yalnızca rakam ve noktaysa makine adı değil, IPv4 yazılmak istenmiştir.
            return value.matches("((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\\.(?!$)|$)){4}");
        }
        return value.matches("[A-Za-z0-9]([A-Za-z0-9.-]{0,252}[A-Za-z0-9])?");
    }

    static boolean isValidPort(String value) {
        return value.matches("[0-9]{1,5}") && Integer.parseInt(value) >= 1
                && Integer.parseInt(value) <= 65535;
    }
}
