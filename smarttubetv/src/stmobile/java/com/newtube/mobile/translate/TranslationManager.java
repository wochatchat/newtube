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
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.OkHttpClient;

/** App-level translation service. Callbacks are always delivered on the main thread. */
public final class TranslationManager {
    public interface Callback {
        void onResult(@NonNull String original, @NonNull String translated, boolean fromCache);
    }

    private static final String PREFS = "newtube_translation";
    public static final int ENGINE_GOOGLE = 0;
    // Keep the first two legacy values invalid so old preferences fall back to Google.
    public static final int ENGINE_MICROSOFT = 3;
    public static final int ENGINE_VOLCENGINE = 4;
    public static final int ENGINE_GOOGLE2 = 5;

    /** Higher values are closer to the user's current reading action. */
    public static final int PRIORITY_BACKGROUND = 10;
    public static final int PRIORITY_PREFETCH = 30;
    public static final int PRIORITY_VISIBLE = 60;
    public static final int PRIORITY_INTERACTIVE = 100;

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_TARGET = "target_language";
    private static final String KEY_ENGINE = "engine";
    private static final String KEY_COMMENT_ORIGINAL = "comment_original";
    private static final String KEY_DESCRIPTION_TRANSLATED_ONLY = "description_translated_only";
    private static final int MAX_BATCH_TEXTS = 20;
    private static final int MAX_BATCH_CHARS = 12000;
    private static final int MAX_TEXT_CHARS = 4500;

    private static final class Pending {
        final List<Callback> callbacks = new ArrayList<>();
        Runnable work;
        TranslationTask task;
        int priority;
    }

    private static final class TranslationTask implements Runnable, Comparable<TranslationTask> {
        final int priority;
        final long sequence;
        final Runnable work;

        TranslationTask(int priority, long sequence, Runnable work) {
            this.priority = priority;
            this.sequence = sequence;
            this.work = work;
        }

        @Override
        public void run() {
            work.run();
        }

        @Override
        public int compareTo(@NonNull TranslationTask other) {
            int byPriority = Integer.compare(other.priority, priority);
            return byPriority != 0 ? byPriority : Long.compare(sequence, other.sequence);
        }
    }

    private static volatile TranslationManager sInstance;

    private final Context mContext;
    private final SharedPreferences mPrefs;
    private final TranslationEngine mGoogleEngine;
    private final TranslationEngine mMicrosoftEngine;
    private final TranslationEngine mVolcengineEngine;
    private final TranslationEngine mGoogle2Engine;
    private final OkHttpClient mHttpClient;
    private final TranslationCache mCache;
    private final Map<String, Pending> mPending = new HashMap<>();
    private final AtomicLong mTaskSequence = new AtomicLong();
    private final ThreadPoolExecutor mWorker = new ThreadPoolExecutor(
            4, 4, 0L, TimeUnit.MILLISECONDS,
            new PriorityBlockingQueue<>(), r -> {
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
        mMicrosoftEngine = new MicrosoftTranslateEngine(mHttpClient);
        mVolcengineEngine = new VolcengineTranslateEngine(mHttpClient);
        mGoogle2Engine = new Google2TranslateEngine(mHttpClient);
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
        return mPrefs.getBoolean(KEY_ENABLED, true);
    }

    public void setEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** When true, translated comments keep the original text above them. */
    public boolean isCommentOriginalVisible() {
        return mPrefs.getBoolean(KEY_COMMENT_ORIGINAL, false);
    }

    public void setCommentOriginalVisible(boolean visible) {
        mPrefs.edit().putBoolean(KEY_COMMENT_ORIGINAL, visible).apply();
    }

    /** When true, a translated video description replaces its original after translation succeeds. */
    public boolean isDescriptionTranslatedOnly() {
        return mPrefs.getBoolean(KEY_DESCRIPTION_TRANSLATED_ONLY, true);
    }

    public void setDescriptionTranslatedOnly(boolean translatedOnly) {
        mPrefs.edit().putBoolean(KEY_DESCRIPTION_TRANSLATED_ONLY, translatedOnly).apply();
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
        return isKnownEngine(value) ? value : ENGINE_GOOGLE;
    }

    public void setEngine(int engine) {
        mPrefs.edit().putInt(KEY_ENGINE, isKnownEngine(engine) ? engine : ENGINE_GOOGLE).apply();
    }

    private static boolean isKnownEngine(int engine) {
        return engine == ENGINE_GOOGLE || engine == ENGINE_MICROSOFT
                || engine == ENGINE_VOLCENGINE || engine == ENGINE_GOOGLE2;
    }

    /** A short status suitable for the translation settings page. */
    @NonNull
    public String healthStatus() {
        return mPrefs.getString("health_status_" + engine().id(), "unknown");
    }

    public void clearHealthStatus() {
        mPrefs.edit().remove("health_status_" + engine().id()).apply();
    }

    private void recordHealth(@NonNull TranslationEngine engine, boolean success) {
        mPrefs.edit().putString("health_status_" + engine.id(), success ? "ok" : "error").apply();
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

    /** Translates one string asynchronously at interactive priority. */
    public void translate(@NonNull String text, @NonNull Callback callback) {
        translate(text, PRIORITY_INTERACTIVE, callback);
    }

    /** Translates one string asynchronously with a caller-selected priority. */
    public void translate(@NonNull String text, int priority, @NonNull Callback callback) {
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
                if (priority > pending.priority && pending.task != null
                        && mWorker.getQueue().remove(pending.task)) {
                    pending.priority = priority;
                    pending.task = new TranslationTask(priority, mTaskSequence.getAndIncrement(), pending.work);
                    mWorker.execute(pending.task);
                }
                return;
            }
            pending = new Pending();
            pending.callbacks.add(callback);
            mPending.put(pendingKey, pending);
        }
        final Pending request = pendingFor(pendingKey);
        synchronized (mPending) {
            request.priority = priority;
            request.work = () -> {
            String translated = mCache.get(engine.id(), target, original);
            boolean fromCache = translated != null;
            if (translated == null) {
                translated = original;
                try {
                    List<String> values = translateChunk(engine, Collections.singletonList(original), target);
                    if (values.size() == 1 && values.get(0) != null && !values.get(0).isEmpty()) {
                        translated = values.get(0);
                        mCache.put(engine.id(), target, original, translated);
                    }
                } catch (IOException | RuntimeException ignored) {
                    recordHealth(engine, false);
                    // The original is the deliberate offline/error fallback.
                }
                if (!original.equals(translated)) {
                    recordHealth(engine, true);
                }
            }
            final String result = translated;
            final boolean resultFromCache = fromCache;
            mMain.post(() -> {
                List<Callback> callbacks;
                synchronized (mPending) {
                    Pending current = mPending.remove(pendingKey);
                    callbacks = current != null
                            ? new ArrayList<>(current.callbacks) : Collections.emptyList();
                }
                for (Callback item : callbacks) {
                    item.onResult(original, result, resultFromCache);
                }
            });
            };
            request.task = new TranslationTask(priority, mTaskSequence.getAndIncrement(), request.work);
            mWorker.execute(request.task);
        }
    }

    private void submit(int priority, @NonNull Runnable work) {
        mWorker.execute(new TranslationTask(priority, mTaskSequence.getAndIncrement(), work));
    }

    @NonNull
    private Pending pendingFor(@NonNull String key) {
        synchronized (mPending) {
            return mPending.get(key);
        }
    }

    @NonNull
    private TranslationEngine engine() {
        switch (getEngine()) {
            case ENGINE_MICROSOFT:
                return mMicrosoftEngine;
            case ENGINE_VOLCENGINE:
                return mVolcengineEngine;
            case ENGINE_GOOGLE2:
                return mGoogle2Engine;
            case ENGINE_GOOGLE:
            default:
                return mGoogleEngine;
        }
    }

    /** Changes the priority of a queued single-text translation without adding another callback. */
    public void reprioritize(@NonNull String text, int priority) {
        if (text.trim().isEmpty()) {
            return;
        }
        TranslationEngine engine = engine();
        String key = engine.id() + "\\n" + getTargetLanguage() + "\\n" + text;
        synchronized (mPending) {
            Pending pending = mPending.get(key);
            if (pending == null || pending.task == null || pending.priority == priority
                    || !mWorker.getQueue().remove(pending.task)) {
                return;
            }
            pending.priority = priority;
            pending.task = new TranslationTask(priority, mTaskSequence.getAndIncrement(), pending.work);
            mWorker.execute(pending.task);
        }
    }

    /** Batch translation defaults to background priority. */
    public void translate(@NonNull List<String> texts, @NonNull BatchCallback callback) {
        translate(texts, PRIORITY_BACKGROUND, callback);
    }

    /** Batch translation preserves input order and accepts a dynamic caller priority. */
    public void translate(@NonNull List<String> texts, int priority, @NonNull BatchCallback callback) {
        if (!isEnabled() || texts.isEmpty()) {
            callback.onResult(texts, texts);
            return;
        }
        final String target = getTargetLanguage();
        final TranslationEngine engine = engine();
        submit(priority, () -> {
            List<String> result = new ArrayList<>(texts.size());
            List<String> misses = new ArrayList<>();
            List<Integer> missPositions = new ArrayList<>();
            for (int i = 0; i < texts.size(); i++) {
                String text = texts.get(i);
                String cached = mCache.get(engine.id(), target, text);
                if (cached == null) {
                    misses.add(text);
                    missPositions.add(i);
                    result.add(null);
                } else {
                    result.add(cached);
                }
            }
            int missIndex = 0;
            while (missIndex < misses.size()) {
                int end = chunkEnd(misses, missIndex);
                List<String> chunk = misses.subList(missIndex, end);
                List<String> translated = null;
                try {
                    translated = translateChunk(engine, chunk, target);
                    if (translated.size() != chunk.size()) {
                        throw new IOException("translation batch size mismatch");
                    }
                    recordHealth(engine, true);
                } catch (IOException | RuntimeException ignored) {
                    recordHealth(engine, false);
                }
                for (int chunkIndex = 0; chunkIndex < chunk.size(); chunkIndex++) {
                    String original = chunk.get(chunkIndex);
                    String value = translated != null ? translated.get(chunkIndex) : null;
                    if (value == null || value.isEmpty()) {
                        value = original;
                    } else {
                        mCache.put(engine.id(), target, original, value);
                    }
                    result.set(missPositions.get(missIndex + chunkIndex), value);
                }
                missIndex = end;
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

    @NonNull
    private static List<String> translateChunk(@NonNull TranslationEngine engine, @NonNull List<String> values,
                                                @NonNull String target) throws IOException {
        List<String> expanded = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (String value : values) {
            List<String> parts = splitText(value);
            expanded.addAll(parts);
            counts.add(parts.size());
        }
        List<String> translated = engine.translate(expanded, target);
        if (translated.size() != expanded.size()) {
            throw new IOException("translation chunk size mismatch");
        }
        List<String> result = new ArrayList<>(values.size());
        int offset = 0;
        for (int count : counts) {
            StringBuilder merged = new StringBuilder();
            for (int i = 0; i < count; i++) {
                merged.append(translated.get(offset++));
            }
            result.add(merged.toString());
        }
        return result;
    }

    @NonNull
    private static List<String> splitText(@NonNull String value) throws IOException {
        if (value.length() <= MAX_TEXT_CHARS) {
            return Collections.singletonList(value);
        }
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (start < value.length()) {
            int end = Math.min(value.length(), start + MAX_TEXT_CHARS);
            if (end < value.length()) {
                int split = value.lastIndexOf('\n', end);
                if (split <= start + MAX_TEXT_CHARS / 2) {
                    split = value.lastIndexOf(' ', end);
                }
                if (split > start + MAX_TEXT_CHARS / 2) {
                    end = split + 1;
                }
            }
            if (end <= start) {
                throw new IOException("unable to split translation text");
            }
            parts.add(value.substring(start, end));
            start = end;
        }
        return parts;
    }

    private static int chunkEnd(List<String> values, int start) {
        int end = start;
        int expandedTexts = 0;
        int chars = 0;
        while (end < values.size()) {
            String value = values.get(end);
            int length = value != null ? value.length() : 0;
            int parts = (length + MAX_TEXT_CHARS - 1) / MAX_TEXT_CHARS;
            parts = Math.max(1, parts);
            int nextChars = chars + length;
            int nextTexts = expandedTexts + parts;
            if (end > start && (nextTexts > MAX_BATCH_TEXTS || nextChars > MAX_BATCH_CHARS)) {
                break;
            }
            expandedTexts = nextTexts;
            chars = nextChars;
            end++;
        }
        return Math.max(start + 1, end);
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
