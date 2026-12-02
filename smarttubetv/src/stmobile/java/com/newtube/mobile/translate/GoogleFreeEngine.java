package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONArray;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Google Translate's public web endpoint. It needs no user key, but is deliberately isolated
 * behind TranslationEngine so another provider can replace it without changing UI code.
 */
public final class GoogleFreeEngine implements TranslationEngine {
    private static final String ENDPOINT = "https://translate.googleapis.com/translate_a/single";
    private static final int MAX_TEXT_LENGTH = 4500;
    private final OkHttpClient mClient;
    private final ExecutorService mWorkers = Executors.newFixedThreadPool(4, r -> {
        Thread thread = new Thread(r, "newtube-google-translation");
        thread.setDaemon(true);
        return thread;
    });

    public GoogleFreeEngine(@NonNull OkHttpClient client) {
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage) throws IOException {
        if (texts.size() <= 1) {
            List<String> result = new ArrayList<>(texts.size());
            for (String text : texts) {
                result.add(translateOne(text, targetLanguage));
            }
            return result;
        }
        List<Future<String>> futures = new ArrayList<>(texts.size());
        for (String text : texts) {
            futures.add(mWorkers.submit(() -> translateOne(text, targetLanguage)));
        }
        List<String> result = new ArrayList<>(texts.size());
        for (Future<String> future : futures) {
            try {
                result.add(future.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("translation interrupted", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException) {
                    throw (IOException) cause;
                }
                throw new IOException("translation request failed", cause);
            }
        }
        return result;
    }

    private String translateOne(String text, String targetLanguage) throws IOException {
        if (text.isEmpty()) {
            return text;
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            text = text.substring(0, MAX_TEXT_LENGTH);
        }
        String url = ENDPOINT + "?client=gtx&sl=auto&tl=" + encode(targetLanguage)
                + "&dt=t&q=" + encode(text);
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "NewTube/translation")
                .build();
        try (Response response = TranslationNetwork.execute(mClient, request)) {
            if (!response.isSuccessful()) {
                throw new IOException("translation HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("translation empty response");
            }
            return parseTranslated(body.string());
        }
    }

    private static String parseTranslated(String json) throws IOException {
        try {
            JSONArray rows = new JSONArray(json).optJSONArray(0);
            if (rows == null) {
                throw new IOException("translation response has no segments");
            }
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray segment = rows.optJSONArray(i);
                if (segment != null) {
                    String value = segment.optString(0, "");
                    if (!value.isEmpty()) {
                        result.append(value);
                    }
                }
            }
            if (result.length() == 0) {
                throw new IOException("translation response has no text");
            }
            return result.toString();
        } catch (org.json.JSONException e) {
            throw new IOException("invalid translation response", e);
        }
    }

    private static String encode(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        // The free endpoint does not expose a stable detection-only contract. TranslationManager
        // uses the source=auto request and skips only when the caller already knows the locale.
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "google-free";
    }
}
