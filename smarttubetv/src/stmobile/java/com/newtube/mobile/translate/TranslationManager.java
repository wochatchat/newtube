package com.newtube.mobile.translate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;

/** App-level translation service. Callbacks are always delivered on the main thread. */
public final class TranslationManager {
    public interface Callback {
        void onResult(@NonNull String original, @NonNull String translated, boolean fromCache);
    }

    private static final String PREFS = "newtube_translation";
    public static final int ENGINE_GOOGLE = 0;
    public static final int ENGINE_LIBRE = 1;
    public static final int ENGINE_DEEPL = 2;

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_TARGET = "target_language";
    private static final String KEY_ENGINE = "engine";
    private static final String KEY_LIBRE_URL = "libre_url";
    private static final String KEY_DEEPL_KEY = "deepl_key";

    private static final class Pending {
        final List<Callback> callbacks = new ArrayList<>();
    }

    private static volatile TranslationManager sInstance;

    private final Context mContext;
    private final SharedPreferences mPrefs;
    private final TranslationEngine mGoogleEngine;
    private final OkHttpClient mHttpClient;
    private final TranslationCache mCache;
    private final Map<String, Pending> mPending = new HashMap<>();
    private final ExecutorService mWorker = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "newtube-translation");
        thread.setDaemon(true);
        return thread;
    });
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private TranslationManager(@NonNull Context context) {
        mContext = context.getApplicationContext();
        mPrefs = mContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        mHttpClient = new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build();
        mGoogleEngine = new GoogleFreeEngine(mHttpClient);
        mCache = new TranslationCache(mContext);
    }

    @NonNull
    public static TranslationManager instance(@NonNull Context context) {
        TranslationManager manager = sInstance;
        if (manager == null) {
            synchronized (TranslationManager.class) {
                manager = sInstance;
                if (manager == null) {
                    manager = new TranslationManager(context);
                    sInstance = manager;
                }
            }
        }
        return manager;
    }

    public boolean isEnabled() {
        return mPrefs.getBoolean(KEY_ENABLED, false);
    }

    public void setEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Raw setting; an empty value means follow the device language. */
    @NonNull
    public String getTargetLanguageSetting() {
        return mPrefs.getString(KEY_TARGET, "");
    }

    @NonNull
    public String getTargetLanguage() {
        String value = getTargetLanguageSetting();
        return value.trim().isEmpty() ? systemLanguage() : value;
    }

    public void setTargetLanguage(@NonNull String language) {
        mPrefs.edit().putString(KEY_TARGET, normalizeLanguage(language)).apply();
    }

    public int getEngine() {
        int value = mPrefs.getInt(KEY_ENGINE, ENGINE_GOOGLE);
        return value == ENGINE_LIBRE || value == ENGINE_DEEPL ? value : ENGINE_GOOGLE;
    }

    public void setEngine(int engine) {
        int value = engine == ENGINE_LIBRE || engine == ENGINE_DEEPL ? engine : ENGINE_GOOGLE;
        mPrefs.edit().putInt(KEY_ENGINE, value).apply();
    }

    @NonNull
    public String getLibreUrl() {
        return mPrefs.getString(KEY_LIBRE_URL, "");
    }

    public void setLibreUrl(@NonNull String url) {
        mPrefs.edit().putString(KEY_LIBRE_URL, url.trim()).apply();
    }

    @NonNull
    public String getDeepLKey() {
        return mPrefs.getString(KEY_DEEPL_KEY, "");
    }

    public void setDeepLKey(@NonNull String key) {
        mPrefs.edit().putString(KEY_DEEPL_KEY, key.trim()).apply();
    }

    /** Returns a cached value without starting a network request. */
    @Nullable
    public String cachedTranslation(@NonNull String text) {
        if (!isEnabled() || text.trim().isEmpty()) {
            return null;
        }
        TranslationEngine engine = engine();
        return mCache.getMemory(engine.id(), getTargetLanguage(), text);
    }

    /** Translates one string asynchronously. Disabled or blank input returns the original. */
    public void translate(@NonNull String text, @NonNull Callback callback) {
        if (!isEnabled() || text.trim().isEmpty()) {
            callback.onResult(text, text, true);
            return;
        }
        final String target = getTargetLanguage();
        final String original = text;
        final TranslationEngine engine = engine();
        final String pendingKey = engine.id() + "\\n" + target + "\\n" + original;
        String cached = mCache.getMemory(engine.id(), target, original);
        if (cached != null) {
            callback.onResult(original, cached, true);
            return;
        }
        synchronized (mPending) {
            Pending pending = mPending.get(pendingKey);
            if (pending != null) {
                pending.callbacks.add(callback);
                return;
            }
            pending = new Pending();
            pending.callbacks.add(callback);
            mPending.put(pendingKey, pending);
        }
        final Pending request = pendingFor(pendingKey);
        mWorker.execute(() -> {
            String translated = mCache.get(engine.id(), target, original);
            boolean fromCache = translated != null;
            if (translated == null) {
                translated = original;
                try {
                    List<String> values = engine.translate(Collections.singletonList(original), target);
                    if (values.size() == 1 && values.get(0) != null && !values.get(0).isEmpty()) {
                        translated = values.get(0);
                        mCache.put(engine.id(), target, original, translated);
                    }
                } catch (IOException | RuntimeException ignored) {
                    // The original is the deliberate offline/error fallback.
                }
            }
            final String result = translated;
            final boolean resultFromCache = fromCache;
            mMain.post(() -> {
                synchronized (mPending) {
                    mPending.remove(pendingKey);
                }
                for (Callback item : request.callbacks) {
                    item.onResult(original, result, resultFromCache);
                }
            });
        });
    }

    @NonNull
    private Pending pendingFor(@NonNull String key) {
        synchronized (mPending) {
            return mPending.get(key);
        }
    }

    @NonNull
    private TranslationEngine engine() {
        int engine = getEngine();
        if (engine == ENGINE_LIBRE && !getLibreUrl().isEmpty()) {
            return new LibreTranslateEngine(getLibreUrl(), mHttpClient);
        }
        if (engine == ENGINE_DEEPL && !getDeepLKey().isEmpty()) {
            return new DeepLEngine(getDeepLKey(), mHttpClient);
        }
        return mGoogleEngine;
    }

    /** Batch entry point for a future comments/list implementation; preserves input order. */
    public void translate(@NonNull List<String> texts, @NonNull BatchCallback callback) {
        if (!isEnabled() || texts.isEmpty()) {
            callback.onResult(texts, texts);
            return;
        }
        final String target = getTargetLanguage();
        final TranslationEngine engine = engine();
        mWorker.execute(() -> {
            List<String> result = new ArrayList<>(texts.size());
            List<String> misses = new ArrayList<>();
            for (String text : texts) {
                String cached = mCache.get(engine.id(), target, text);
                if (cached == null) {
                    misses.add(text);
                    result.add(null);
                } else {
                    result.add(cached);
                }
            }
            if (!misses.isEmpty()) {
                try {
                    List<String> translated = engine.translate(misses, target);
                    int missIndex = 0;
                    for (int i = 0; i < result.size(); i++) {
                        if (result.get(i) == null) {
                            String value = missIndex < translated.size() ? translated.get(missIndex) : null;
                            String original = texts.get(i);
                            result.set(i, value == null || value.isEmpty() ? original : value);
                            if (value != null && !value.isEmpty()) {
                                mCache.put(engine.id(), target, original, value);
                            }
                            missIndex++;
                        }
                    }
                } catch (IOException | RuntimeException ignored) {
                    for (int i = 0; i < result.size(); i++) {
                        if (result.get(i) == null) {
                            result.set(i, texts.get(i));
                        }
                    }
                }
            }
            for (int i = 0; i < result.size(); i++) {
                if (result.get(i) == null) {
                    result.set(i, texts.get(i));
                }
            }
            List<String> completed = result;
            mMain.post(() -> callback.onResult(texts, completed));
        });
    }

    public interface BatchCallback {
        void onResult(@NonNull List<String> originals, @NonNull List<String> translated);
    }

    @NonNull
    private static String systemLanguage() {
        Locale locale = Locale.getDefault();
        String language = locale.getLanguage();
        String country = locale.getCountry();
        return country.isEmpty() ? language : language + "-" + country;
    }

    @NonNull
    private static String normalizeLanguage(@NonNull String language) {
        return language.replace('_', '-').trim();
    }
}
