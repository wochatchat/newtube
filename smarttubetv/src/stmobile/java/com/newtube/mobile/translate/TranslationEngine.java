package com.newtube.mobile.translate;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.List;

/** A text translation provider. Implementations must not touch the main thread. */
public interface TranslationEngine {
    /**
     * Translates the supplied texts in order. The implementation may batch or split requests,
     * but must return one value for every input value.
     */
    @NonNull
    List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage) throws IOException;

    /** Returns the detected BCP-47 language, or null when the provider did not return one. */
    @Nullable
    String detectLanguage(@NonNull String text) throws IOException;

    /** Stable name used as part of the cache key and settings storage. */
    @NonNull
    String id();
}
