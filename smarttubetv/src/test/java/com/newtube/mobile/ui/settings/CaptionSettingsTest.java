package com.newtube.mobile.ui.settings;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.SharedPreferences;

import com.newtube.mobile.player.CaptionPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CaptionSettingsTest {
    private Application app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        CaptionPreferences.prefs(app).edit().clear().apply();
    }

    @Test public void settingsAndCcUseOneObservablePreference() {
        SettingsRow row = PlayerPages.captionVisibility(app);
        List<Boolean> seen = new ArrayList<>();
        SharedPreferences.OnSharedPreferenceChangeListener listener =
                (prefs, key) -> seen.add(CaptionPreferences.isEnabled(app));
        CaptionPreferences.prefs(app).registerOnSharedPreferenceChangeListener(listener);
        try {
            assertTrue(row.checked.getAsBoolean());
            row.toggle.set(false);
            assertFalse(CaptionPreferences.isEnabled(app));
            CaptionPreferences.toggle(app);
            assertTrue(row.checked.getAsBoolean());
            CaptionPreferences.toggle(app);
            assertFalse(PlayerPages.captionVisibility(app).checked.getAsBoolean());
            row.toggle.set(true);
            assertEquals(Arrays.asList(false, true, false, true), seen);
        } finally {
            CaptionPreferences.prefs(app).unregisterOnSharedPreferenceChangeListener(listener);
        }
    }

    @Test public void languageChoiceAndPlayerPickRoundTrip() {
        SettingsRow choice = PlayerPages.captionLanguage(app);
        assertEquals(0, choice.currentIndex());
        assertEquals(CaptionPreferences.SYSTEM, choice.currentOption().value);
        PlayerPages.captionVisibility(app).toggle.set(false);
        choice.pick.pick("zh-Hant");
        assertEquals("zh-Hant", choice.currentOption().value);
        assertFalse(CaptionPreferences.isEnabled(app));
        CaptionPreferences.selectTrack(app, "es-419");
        assertTrue(PlayerPages.captionVisibility(app).checked.getAsBoolean());
        assertEquals("es-419", PlayerPages.captionLanguage(app).currentOption().value);
        choice.pick.pick(CaptionPreferences.SYSTEM);
        assertEquals(0, PlayerPages.captionLanguage(app).currentIndex());
    }
}
