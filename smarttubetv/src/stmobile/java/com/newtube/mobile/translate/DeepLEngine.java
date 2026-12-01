package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** DeepL Free API provider. The API key is supplied by the local settings store. */
public final class DeepLEngine implements TranslationEngine {
    private static final String ENDPOINT = "https://api-free.deepl.com/v2/translate";
    private final OkHttpClient mClient;
    private final String mApiKey;

    public DeepLEngine(@NonNull String apiKey, @NonNull OkHttpClient client) {
        mApiKey = apiKey.trim();
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage) throws IOException {
        if (mApiKey.isEmpty()) {
            throw new IOException("DeepL API key is not configured");
        }
        FormBody.Builder form = new FormBody.Builder()
                .add("target_lang", deepLTarget(targetLanguage));
        for (String text : texts) {
            form.add("text", text);
        }
        Request request = new Request.Builder()
                .url(ENDPOINT)
                .header("Accept", "application/json")
                .header("Authorization", "DeepL-Auth-Key " + mApiKey)
                .header("User-Agent", "NewTube/translation")
                .post(form.build())
                .build();
        try (Response response = TranslationNetwork.execute(mClient, request)) {
            if (!response.isSuccessful()) {
                throw new IOException("DeepL HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("DeepL empty response");
            }
            return parse(body.string(), texts.size());
        }
    }

    private static List<String> parse(String json, int expected) throws IOException {
        try {
            JSONArray translations = new JSONObject(json).optJSONArray("translations");
            if (translations == null || translations.length() != expected) {
                throw new IOException("DeepL response has an unexpected number of translations");
            }
            List<String> result = new ArrayList<>(expected);
            for (int i = 0; i < translations.length(); i++) {
                String value = translations.getJSONObject(i).optString("text", "");
                if (value.isEmpty()) {
                    throw new IOException("DeepL response contains empty text");
                }
                result.add(value);
            }
            return result;
        } catch (org.json.JSONException e) {
            throw new IOException("invalid DeepL response", e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "deepl-free";
    }

    private static String deepLTarget(String language) {
        String value = language.replace('-', '_').toUpperCase(Locale.US);
        if ("ZH_CN".equals(value) || "ZH".equals(value)) {
            return "ZH-HANS";
        }
        if ("EN_US".equals(value) || "EN".equals(value)) {
            return "EN-US";
        }
        return value;
    }
}
