package com.newtube.mobile.player;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Tracks;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.TrackFormat;

import java.util.Locale;
import java.util.Objects;

/** Resolve a fresh text group for this source. DASH IDs are reused between videos and SABR
 * translations can all share the original track's ID. Never persist an ID as a language. */
final class CaptionSelection {
    final Tracks.Group group;
    final int index;

    private CaptionSelection(Tracks.Group group, int index) {
        this.group = group;
        this.index = index;
    }

    static CaptionSelection find(Tracks tracks, Locale preferred, FormatItem explicit) {
        CaptionSelection best = null;
        int bestScore = -1;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                String label = Media3FormatConverter.pickLanguage(format);
                if (explicit != null && Objects.equals(explicit.getFormatId(), format.id)
                        && Objects.equals(SubtitleTrack.languageCode(explicit), format.language)
                        && Objects.equals(explicit.getLanguage(), TrackFormat.normalizeLanguage(label))) {
                    return new CaptionSelection(group, i);
                }
                int score = score(preferred, format.language, SubtitleTrack.isAuto(label));
                if (score > bestScore) {
                    best = new CaptionSelection(group, i);
                    bestScore = score;
                }
            }
        }
        return best;
    }

    // An available translation in the requested language beats unrelated original subtitles.
    // Prefer authored tracks within a language, and keep the source order for ties.
    static int score(Locale preferred, String tag, boolean auto) {
        int quality = auto ? 0 : 2;
        if (tag == null) return quality;
        Locale candidate = Locale.forLanguageTag(tag);
        if (candidate.getLanguage().isEmpty() || !candidate.getLanguage().equals(preferred.getLanguage())) {
            return quality;
        }
        int match = 10;
        String script = scriptOf(preferred);
        if (!script.isEmpty() && !scriptOf(candidate).isEmpty()) {
            match += script.equals(scriptOf(candidate)) ? 4 : -4;
        }
        return match + quality + (candidate.equals(preferred) ? 1 : 0);
    }

    private static String scriptOf(Locale locale) {
        if (!locale.getScript().isEmpty() || !"zh".equals(locale.getLanguage())) return locale.getScript();
        switch (locale.getCountry()) {
            case "HK": case "MO": case "TW": return "Hant";
            case "CN": case "SG": return "Hans";
            default: return "";
        }
    }
}
