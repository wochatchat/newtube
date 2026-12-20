package com.newtube.mobile.player;

import static org.junit.Assert.*;

import android.app.Application;
import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.dash.manifest.DashManifest;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.youtubeapi.formatbuilders.mpdbuilder.YouTubeMPDBuilder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CaptionSelectionTest {
    private Application app;
    private DefaultTrackSelector selector;
    private Media3TrackAdapter adapter;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        CaptionPreferences.prefs(app).edit().clear().apply();
        selector = new DefaultTrackSelector(app);
        adapter = new Media3TrackAdapter(app, selector);
    }

    private Tracks.Group track(String id, String tag, String label) {
        Format format = new Format.Builder().setId(id).setLanguage(tag).setLabel(label)
                .setSampleMimeType(MimeTypes.TEXT_VTT).build();
        return new Tracks.Group(new TrackGroup(id + label, format), false,
                new int[]{C.FORMAT_HANDLED}, new boolean[]{false});
    }

    private void load(Tracks.Group... groups) {
        adapter.onSourceChanged();
        adapter.onTracksChanged(new Tracks(Arrays.asList(groups)));
    }

    private void selected(Tracks.Group group) {
        assertFalse(selector.getParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertTrue(selector.getParameters().overrides.containsKey(group.getMediaTrackGroup()));
        assertEquals(1, selector.getParameters().overrides.size());
    }

    private void off() {
        assertTrue(selector.getParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertTrue(selector.getParameters().overrides.isEmpty());
    }

    @Test public void freshInstallFollowsSystemAndCanReturnToIt() {
        assertTrue(CaptionPreferences.isEnabled(app));
        assertEquals("", CaptionPreferences.language(app));
        Locale system = CaptionPreferences.systemLocale();
        assertEquals(system, CaptionPreferences.preferredLocale(app));
        CaptionPreferences.setLanguage(app, "zh-Hant");
        assertEquals("Hant", CaptionPreferences.preferredLocale(app).getScript());
        CaptionPreferences.setLanguage(app, CaptionPreferences.SYSTEM);
        assertEquals(system, CaptionPreferences.preferredLocale(app));
    }

    @Test public void emptyAndUnsupportedVideosDoNotDisableFutureCaptions() {
        load();
        off();
        Tracks.Group english = track("1", "en", "English");
        load(new Tracks.Group(english.getMediaTrackGroup(), false,
                new int[]{C.FORMAT_UNSUPPORTED_TYPE}, new boolean[]{false}));
        off();
        assertTrue(CaptionPreferences.isEnabled(app));
        adapter.onTracksChanged(new Tracks(Collections.singletonList(english)));
        selected(english);
    }

    @Test public void toggleSurvivesNewVideosAndDoesNotLoseLanguage() {
        CaptionPreferences.setLanguage(app, "ja");
        Tracks.Group japanese = track("2", "ja", "Japonés");
        load(japanese);
        selected(japanese);
        CaptionPreferences.setEnabled(app, false);
        adapter.refreshCaptions(false, true);
        off();
        load(track("2", "fr", "Français"), japanese);
        off();
        CaptionPreferences.setEnabled(app, true);
        adapter.refreshCaptions(false, true);
        selected(japanese);
        assertEquals("ja", CaptionPreferences.language(app));
    }

    @Test public void prefersScriptThenManualAndFallsBackWithoutWriting() {
        CaptionPreferences.setLanguage(app, "zh-CN");
        Tracks.Group traditional = track("1", "zh-Hant", "繁體中文");
        Tracks.Group translated = track("2", "zh-Hans", "简体中文*");
        Tracks.Group manual = track("3", "zh-Hans", "简体中文");
        load(traditional, translated);
        selected(translated);
        load(traditional, translated, manual);
        selected(manual);
        Tracks.Group fallback = track("3", "es", "Español");
        load(track("1", "en", "English*"), fallback);
        selected(fallback);
        assertEquals("zh-CN", CaptionPreferences.language(app));
        load(traditional, translated, manual);
        selected(manual);
    }

    @Test public void explicitTrackDoesNotPinAReusedIdOnTheNextVideo() {
        CaptionPreferences.setEnabled(app, false);
        Tracks.Group original = track("a.en", "en", "English");
        Tracks.Group first = track("a.en", "fr", "Français");
        Tracks.Group second = track("a.en", "fr", "Français*");
        load(original, first, second);
        FormatItem pick = adapter.getFormats(FormatItem.TYPE_SUBTITLE).get(2);
        CaptionPreferences.selectTrack(app, SubtitleTrack.languageCode(pick));
        adapter.selectFormat(pick);
        selected(second);
        assertTrue(CaptionPreferences.isEnabled(app));
        assertEquals("fr", CaptionPreferences.language(app));
        load(original, first, second);
        selected(first);
    }

    @Test public void errorsDoNotWritePrefsAndTextDoesNotEnableVideo() {
        Tracks.Group english = track("1", "en", "English");
        load(english);
        adapter.setVideoTrackDisabled(true);
        adapter.refreshCaptions(true, true);
        off();
        assertTrue(CaptionPreferences.isEnabled(app));
        adapter.refreshCaptions(false, false);
        selected(english);
        assertTrue(selector.getParameters().disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
    }

    @Test public void generatedDashPreservesTagAndLocalizedLabelOnBothPaths() throws Exception {
        MediaSubtitle sub = new MediaSubtitle() {
            public String getBaseUrl() { return "https://example.org/sub.vtt"; }
            public String getLanguageCode() { return "ja"; }
            public String getName() { return "日语*"; }
            public String getMimeType() { return "text/vtt"; }
            public String getCodecs() { return "wvtt"; }
            public String getVssId() { return "a.en"; }
            public String getType() { return "asr"; }
            public boolean isTranslatable() { return true; }
        };
        MediaItemFormatInfo info = (MediaItemFormatInfo) Proxy.newProxyInstance(
                MediaItemFormatInfo.class.getClassLoader(), new Class<?>[]{MediaItemFormatInfo.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "containsDashFormats": return true;
                        case "getAdaptiveFormats": return Collections.emptyList();
                        case "getLengthSeconds": return "60";
                        case "getSubtitles": return Collections.singletonList(sub);
                        default: throw new AssertionError(method);
                    }
                });
        DirectMpd.Recorder recorder = new DirectMpd.Recorder();
        assertTrue(YouTubeMPDBuilder.writeTo(info, recorder));
        Uri base = Uri.parse("https://example.org/video.mpd");
        Media3SourceFactory.StaticDashManifestParser parser = new Media3SourceFactory.StaticDashManifestParser();
        for (DashManifest manifest : Arrays.asList(parser.parse(recorder.replay(), base),
                parser.parse(base, YouTubeMPDBuilder.from(info).build()))) {
            Format format = manifest.getPeriod(0).adaptationSets.get(0).representations.get(0).format;
            assertEquals("ja", format.language);
            assertEquals("日语*", format.label);
        }
    }
}
