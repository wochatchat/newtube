package com.newtube.mobile.player;

import android.content.Context;
import android.content.SharedPreferences;

/** Shared mobile preference for the fixed video-quality switch. */
public final class FixedQualityPreference {
    private static final String PREFS = "newtube_playback_quality";
    private static final String KEY_FIXED = "fixed_quality";
    private static final String KEY_HEIGHT = "fixed_quality_height";
    private static final String KEY_FRAME_RATE = "fixed_quality_frame_rate";

    private FixedQualityPreference() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isFixed(Context context) {
        return prefs(context).getBoolean(KEY_FIXED, false);
    }

    public static void setFixed(Context context, boolean fixed) {
        prefs(context).edit().putBoolean(KEY_FIXED, fixed).apply();
    }

    public static int getHeight(Context context) {
        return prefs(context).getInt(KEY_HEIGHT, 0);
    }

    public static void setHeight(Context context, int height) {
        if (height > 0) {
            prefs(context).edit().putInt(KEY_HEIGHT, height).apply();
        }
    }

    public static int getFrameRate(Context context) {
        return prefs(context).getInt(KEY_FRAME_RATE, 0);
    }

    public static void setFrameRate(Context context, int frameRate) {
        if (frameRate > 0) {
            prefs(context).edit().putInt(KEY_FRAME_RATE, frameRate).apply();
        }
    }
}
