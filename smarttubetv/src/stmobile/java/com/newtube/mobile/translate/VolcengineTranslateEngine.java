package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Volcengine's web translation endpoint. */
public final class VolcengineTranslateEngine implements TranslationEngine {
    private static final String ENDPOINT =
            "https://translate.volcengine.com/crx/translate/v1/";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient mClient;

    public VolcengineTranslateEngine(@NonNull OkHttpClient client) {
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage)
            throws IOException {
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
        JSONObject payload;
        try {
            payload = new JSONObject()
                    .put("source_language", "auto")
                    .put("target_language", targetCode(targetLanguage))
                    .put("text", text);
        } catch (JSONException e) {
            throw new IOException("invalid Volcengine translation request", e);
        }
        Request request = new Request.Builder()
                .url(ENDPOINT)
                .header("Accept", "application/json")
                .header("User-Agent", "NewTube/translation")
                .post(RequestBody.create(JSON, payload.toString()))
                .build();
        try (Response response = TranslationNetwork.execute(mClient, request)) {
            if (!response.isSuccessful()) {
                throw new IOException("Volcengine translation HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Volcengine translation empty response");
            }
            return parseResponse(body.string());
        }
    }

    @NonNull
    static String parseResponse(@NonNull String json) throws IOException {
        try {
            JSONObject response = new JSONObject(json);
            JSONObject base = response.optJSONObject("base_resp");
            if (base != null && base.optInt("status_code", 0) != 0) {
                throw new IOException("Volcengine response status "
                        + base.optInt("status_code"));
            }
            String value = response.optString("translation", "");
            if (value.isEmpty()) {
                throw new IOException("Volcengine response contains no translation");
            }
            return value;
        } catch (JSONException e) {
            throw new IOException("invalid Volcengine translation response", e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "volcengine-web";
    }

    private static String targetCode(String language) {
        String normalized = language.replace('_', '-');
        if (normalized.equalsIgnoreCase("zh-CN")
                || normalized.equalsIgnoreCase("zh-Hans")
                || normalized.equalsIgnoreCase("zh")) {
            return "zh";
        }
        return normalized;
    }
}
