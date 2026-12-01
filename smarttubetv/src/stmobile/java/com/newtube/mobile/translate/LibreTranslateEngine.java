package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** LibreTranslate provider for users who operate their own translation endpoint. */
public final class LibreTranslateEngine implements TranslationEngine {
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient mClient;
    private final String mEndpoint;

    public LibreTranslateEngine(@NonNull String endpoint) {
        this(endpoint, new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build());
    }

    public LibreTranslateEngine(@NonNull String endpoint, @NonNull OkHttpClient client) {
        mEndpoint = normalizeEndpoint(endpoint);
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage) throws IOException {
        List<String> result = new ArrayList<>(texts.size());
        for (String text : texts) {
            result.add(translateOne(text, targetLanguage));
        }
        return result;
    }

    private String translateOne(String text, String targetLanguage) throws IOException {
        if (text.isEmpty()) {
            return text;
        }
        try {
            JSONObject payload = new JSONObject()
                    .put("q", text)
                    .put("source", "auto")
                    .put("target", languageCode(targetLanguage))
                    .put("format", "text");
            Request request = new Request.Builder()
                    .url(mEndpoint + "/translate")
                    .header("Accept", "application/json")
                    .header("User-Agent", "NewTube/translation")
                    .post(RequestBody.create(JSON, payload.toString()))
                    .build();
            try (Response response = TranslationNetwork.execute(mClient, request)) {
                if (!response.isSuccessful()) {
                    throw new IOException("LibreTranslate HTTP " + response.code());
                }
                ResponseBody body = response.body();
                if (body == null) {
                    throw new IOException("LibreTranslate empty response");
                }
                JSONObject value = new JSONObject(body.string());
                String translated = value.optString("translatedText", "");
                if (translated.isEmpty()) {
                    throw new IOException("LibreTranslate response has no text");
                }
                return translated;
            }
        } catch (org.json.JSONException | IllegalArgumentException e) {
            throw new IOException("invalid LibreTranslate request or response", e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "libre:" + mEndpoint;
    }

    private static String normalizeEndpoint(String endpoint) {
        String value = endpoint.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String languageCode(String language) {
        int separator = language.indexOf('-');
        return separator > 0 ? language.substring(0, separator) : language;
    }
}
