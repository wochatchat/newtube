package com.newtube.mobile.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;

import java.util.Locale;

/** The settings page and CC button share these values across videos and channels. */
public final class CaptionPreferences {
    private static final String ENABLED = "enabled";
    private static final String LANGUAGE = "language";
    public static final String SYSTEM = "";

    private CaptionPreferences() {}

    public static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("newtube_captions", Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(ENABLED, enabled).apply();
    }

    public static void toggle(Context context) {
        setEnabled(context, !isEnabled(context));
    }

    public static String language(Context context) {
        return prefs(context).getString(LANGUAGE, SYSTEM);
    }

    public static void setLanguage(Context context, String tag) {
        prefs(context).edit().putString(LANGUAGE, tag).apply();
    }

    /** An explicit sheet pick also enables captions. A track with no tag cannot set a preference. */
    public static void selectTrack(Context context, String tag) {
        SharedPreferences.Editor edit = prefs(context).edit().putBoolean(ENABLED, true);
        if (tag != null && !tag.isEmpty() && !"und".equalsIgnoreCase(tag)) {
            edit.putString(LANGUAGE, Locale.forLanguageTag(tag).toLanguageTag());
        }
        edit.apply();
    }

    public static Locale systemLocale() {
        // The app language override changes Locale.getDefault(). Resolve the device language live.
        return Resources.getSystem().getConfiguration().getLocales().get(0);
    }

    static Locale preferredLocale(Context context) {
        String tag = language(context);
        return SYSTEM.equals(tag) ? systemLocale() : Locale.forLanguageTag(tag);
    }
}
