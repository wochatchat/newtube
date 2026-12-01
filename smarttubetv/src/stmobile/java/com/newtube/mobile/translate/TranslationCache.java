package com.newtube.mobile.translate;

import android.content.Context;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small persistent LRU for translated strings. Writes are serialized off the UI thread. */
final class TranslationCache {
    private static final int MAX_ENTRIES = 400;
    private static final String DIRECTORY = "translation-cache";
    private final LruCache<String, String> mMemory = new LruCache<>(MAX_ENTRIES);
    private final File mDirectory;
    private final ExecutorService mWriter = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "newtube-translation-cache");
        thread.setDaemon(true);
        return thread;
    });

    TranslationCache(@NonNull Context context) {
        mDirectory = new File(context.getFilesDir(), DIRECTORY);
        //noinspection ResultOfMethodCallIgnored
        mDirectory.mkdirs();
    }

    @Nullable
    synchronized String getMemory(@NonNull String engine, @NonNull String target, @NonNull String source) {
        return mMemory.get(key(engine, target, source));
    }

    @Nullable
    synchronized String get(@NonNull String engine, @NonNull String target, @NonNull String source) {
        String key = key(engine, target, source);
        String value = mMemory.get(key);
        if (value != null) {
            return value;
        }
        File file = new File(mDirectory, key);
        if (!file.isFile()) {
            return null;
        }
        try {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream input = new java.io.FileInputStream(file)) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
            }
            value = new String(output.toByteArray(), Charset.forName("UTF-8"));
            mMemory.put(key, value);
            // Reads participate in the file-level LRU as well as the in-memory LRU.
            //noinspection ResultOfMethodCallIgnored
            file.setLastModified(System.currentTimeMillis());
            return value;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    void put(@NonNull String engine, @NonNull String target, @NonNull String source, @NonNull String value) {
        final String key = key(engine, target, source);
        synchronized (this) {
            mMemory.put(key, value);
        }
        mWriter.execute(() -> {
            try {
                try (java.io.OutputStream output = new java.io.FileOutputStream(new File(mDirectory, key))) {
                    output.write(value.getBytes(Charset.forName("UTF-8")));
                }
                trimFiles();
            } catch (IOException | RuntimeException ignored) {
                // A cache is an optimization. Translation still succeeds when storage is full.
            }
        });
    }

    private void trimFiles() {
        File[] files = mDirectory.listFiles();
        if (files == null || files.length <= MAX_ENTRIES) {
            return;
        }
        List<File> sorted = new ArrayList<>();
        Collections.addAll(sorted, files);
        Collections.sort(sorted, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < sorted.size() - MAX_ENTRIES; i++) {
            //noinspection ResultOfMethodCallIgnored
            sorted.get(i).delete();
        }
    }

    private static String key(String engine, String target, String source) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((engine + "\n" + target + "\n" + source)
                    .getBytes(Charset.forName("UTF-8")));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
            }
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
