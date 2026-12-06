package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONArray;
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

/** Microsoft Edge's internal batch translation endpoint. */
public final class MicrosoftTranslateEngine implements TranslationEngine {
    private static final String ENDPOINT =
            "https://edge.microsoft.com/translate/translatetext";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient mClient;

    public MicrosoftTranslateEngine(@NonNull OkHttpClient client) {
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage)
            throws IOException {
        if (texts.isEmpty()) {
            return new ArrayList<>();
        }
        JSONArray payload = new JSONArray();
        for (String text : texts) {
            payload.put(text != null ? text : "");
        }
        String url = ENDPOINT + "?from=&to=" + encodeTarget(targetLanguage)
                + "&isEnterpriseClient=false";
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "NewTube/translation")
                .post(RequestBody.create(JSON, payload.toString()))
                .build();
        try (Response response = TranslationNetwork.execute(mClient, request)) {
            if (!response.isSuccessful()) {
                throw new IOException("Microsoft translation HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Microsoft translation empty response");
            }
            return parseResponse(body.string(), texts);
        }
    }

    @NonNull
    static List<String> parseResponse(@NonNull String json, @NonNull List<String> originals)
            throws IOException {
        try {
            JSONArray response = new JSONArray(json);
            if (response.length() != originals.size()) {
                throw new IOException("Microsoft response has an unexpected number of items");
            }
            List<String> result = new ArrayList<>(originals.size());
            for (int i = 0; i < response.length(); i++) {
                JSONObject item = response.optJSONObject(i);
                JSONArray translations = item != null ? item.optJSONArray("translations") : null;
                JSONObject first = translations != null ? translations.optJSONObject(0) : null;
                String value = first != null ? first.optString("text", "") : "";
                if (value.isEmpty() && originals.get(i) != null && !originals.get(i).isEmpty()) {
                    throw new IOException("Microsoft response contains empty text");
                }
                result.add(value);
            }
            return result;
        } catch (JSONException e) {
            throw new IOException("invalid Microsoft translation response", e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "microsoft-edge";
    }

    private static String encodeTarget(String language) {
        String normalized = language.replace('_', '-');
        if ("zh-CN".equalsIgnoreCase(normalized) || "zh".equalsIgnoreCase(normalized)) {
            normalized = "zh-Hans";
        } else if ("zh-TW".equalsIgnoreCase(normalized)
                || "zh-HK".equalsIgnoreCase(normalized)) {
            normalized = "zh-Hant";
        }
        try {
            return java.net.URLEncoder.encode(normalized, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
