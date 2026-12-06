package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Google translateHtml's shared web-client protocol. */
public final class Google2TranslateEngine implements TranslationEngine {
    private static final MediaType JSON_PROTOBUF =
            MediaType.parse("application/json+protobuf");
    private static final Pattern BREAK_TAG =
            Pattern.compile("<br\\s*/?>[\\t ]*", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENTITY = Pattern.compile(
            "&(#(?:x[0-9a-f]+|[0-9]+)|[a-z]+);", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACEHOLDER = Pattern.compile("<(/?)i(\\d+)>");
    private static final Pattern NEWTUBE_MARKER =
            Pattern.compile("__NEWTUBE_SPAN_(\\d+)__");
    private static final Pattern MARKER_TAG = Pattern.compile(
            "<i(\\d+)>(__NEWTUBE_SPAN_(\\d+)__)</i(\\d+)>",
            Pattern.CASE_INSENSITIVE);
    private final OkHttpClient mClient;

    public Google2TranslateEngine(@NonNull OkHttpClient client) {
        mClient = client;
    }

    @NonNull
    @Override
    public List<String> translate(@NonNull List<String> texts, @NonNull String targetLanguage)
            throws IOException {
        if (texts.isEmpty()) {
            return new ArrayList<>();
        }
        JSONArray requestTexts = new JSONArray();
        for (String text : texts) {
            requestTexts.put(encodeHtml(text != null ? text : ""));
        }
        JSONArray arguments = new JSONArray()
                .put(requestTexts)
                .put("auto")
                .put(googleTarget(targetLanguage));
        JSONArray payload = new JSONArray()
                .put(arguments)
                .put("wt_lib");
        Request request = new Request.Builder()
                .url(Google2Config.ENDPOINT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json+protobuf")
                .header("X-Goog-API-Key", Google2Config.API_KEY)
                .header("User-Agent", "NewTube/translation")
                .post(RequestBody.create(JSON_PROTOBUF, payload.toString()))
                .build();
        try (Response response = TranslationNetwork.execute(mClient, request)) {
            if (!response.isSuccessful()) {
                throw new IOException("Google2 translation HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Google2 translation empty response");
            }
            return parseResponse(body.string(), texts);
        }
    }

    @NonNull
    static List<String> parseResponse(@NonNull String json, @NonNull List<String> originals)
            throws IOException {
        try {
            JSONArray response = new JSONArray(json);
            JSONArray translations = response.optJSONArray(0);
            JSONArray detectedLanguages = response.optJSONArray(1);
            if (translations == null || translations.length() != originals.size()
                    || detectedLanguages == null || detectedLanguages.length() != originals.size()) {
                throw new IOException("Google2 response has an unexpected batch shape");
            }
            List<String> result = new ArrayList<>(originals.size());
            for (int i = 0; i < originals.size(); i++) {
                String translated = decodeHtml(translations.optString(i, ""));
                String original = originals.get(i) != null ? originals.get(i) : "";
                if (!placeholderSignature(encodeHtml(original))
                        .equals(placeholderSignature(translated))) {
                    throw new IOException("Google2 response changed HTML placeholders");
                }
                translated = restoreNewTubeMarkers(translated, original);
                if (!original.isEmpty() && translated.isEmpty()) {
                    throw new IOException("Google2 response contains empty text");
                }
                result.add(translated);
            }
            return result;
        } catch (JSONException e) {
            throw new IOException("invalid Google2 translation response", e);
        }
    }

    @Override
    public String detectLanguage(@NonNull String text) {
        return null;
    }

    @NonNull
    @Override
    public String id() {
        return "google2-html";
    }

    @NonNull
    static String encodeHtml(@NonNull String text) {
        String withLineBreaks = text.replace("\r\n", "<br>")
                .replace('\r', '\n').replace("\n", "<br>");
        Matcher marker = NEWTUBE_MARKER.matcher(withLineBreaks);
        StringBuffer result = new StringBuffer(withLineBreaks.length());
        while (marker.find()) {
            String id = marker.group(1);
            marker.appendReplacement(result, Matcher.quoteReplacement(
                    "<i" + id + ">" + marker.group() + "</i" + id + ">"));
        }
        marker.appendTail(result);
        return result.toString();
    }

    @NonNull
    static String decodeHtml(@NonNull String text) {
        String withLineBreaks = BREAK_TAG.matcher(text).replaceAll("\n");
        Matcher matcher = ENTITY.matcher(withLineBreaks);
        StringBuffer result = new StringBuffer(withLineBreaks.length());
        while (matcher.find()) {
            String replacement = decodeEntity(matcher.group(1));
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    @NonNull
    private static String decodeEntity(String entity) {
        String lower = entity.toLowerCase(Locale.US);
        if ("amp".equals(lower)) {
            return "&";
        }
        if ("lt".equals(lower)) {
            return "<";
        }
        if ("gt".equals(lower)) {
            return ">";
        }
        if ("quot".equals(lower)) {
            return "\"";
        }
        if ("apos".equals(lower) || "#39".equals(lower) || "#x27".equals(lower)) {
            return "'";
        }
        if ("nbsp".equals(lower)) {
            return " ";
        }
        try {
            int radix = lower.startsWith("#x") ? 16 : 10;
            String digits = lower.startsWith("#")
                    ? lower.substring(lower.startsWith("#x") ? 2 : 1) : "";
            if (!digits.isEmpty()) {
                int codePoint = Integer.parseInt(digits, radix);
                if (Character.isValidCodePoint(codePoint)) {
                    return new String(Character.toChars(codePoint));
                }
            }
        } catch (NumberFormatException ignored) {
            // Preserve unknown or malformed entities verbatim.
        }
        return "&" + entity + ";";
    }

    @NonNull
    private static String placeholderSignature(@NonNull String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        List<String> stack = new ArrayList<>();
        List<String> tokens = new ArrayList<>();
        while (matcher.find()) {
            String id = matcher.group(2);
            if (matcher.group(1).isEmpty()) {
                stack.add(id);
                tokens.add("o" + id);
            } else {
                if (stack.isEmpty() || !stack.remove(stack.size() - 1).equals(id)) {
                    return "invalid";
                }
                tokens.add("c" + id);
            }
        }
        if (!stack.isEmpty()) {
            return "invalid";
        }
        Collections.sort(tokens);
        StringBuilder result = new StringBuilder();
        for (String token : tokens) {
            result.append(token).append(';');
        }
        return result.toString();
    }

    @NonNull
    private static String restoreNewTubeMarkers(@NonNull String translated,
                                                 @NonNull String original) throws IOException {
        Matcher expected = NEWTUBE_MARKER.matcher(original);
        List<String> markerIds = new ArrayList<>();
        while (expected.find()) {
            if (markerIds.contains(expected.group(1))) {
                throw new IOException("duplicate protected comment marker");
            }
            markerIds.add(expected.group(1));
        }
        if (markerIds.isEmpty()) {
            return translated;
        }
        Matcher tags = MARKER_TAG.matcher(translated);
        StringBuffer restored = new StringBuffer(translated.length());
        List<String> seen = new ArrayList<>(markerIds.size());
        while (tags.find()) {
            String openingId = tags.group(1);
            String markerId = tags.group(3);
            String closingId = tags.group(4);
            if (!openingId.equals(markerId) || !openingId.equals(closingId)
                    || !markerIds.contains(openingId) || seen.contains(openingId)) {
                throw new IOException("Google2 response changed protected comment markers");
            }
            seen.add(openingId);
            tags.appendReplacement(restored, Matcher.quoteReplacement(tags.group(2)));
        }
        tags.appendTail(restored);
        if (seen.size() != markerIds.size()
                || restored.toString().contains("__NEWTUBE_SPAN_")) {
            throw new IOException("Google2 response lost protected comment markers");
        }
        return restored.toString();
    }

    @NonNull
    static String googleTarget(@NonNull String language) {
        String normalized = language.replace('_', '-');
        if ("zh".equalsIgnoreCase(normalized)
                || "zh-CN".equalsIgnoreCase(normalized)
                || "zh-Hans".equalsIgnoreCase(normalized)) {
            return "zh-CN";
        }
        if ("zh-TW".equalsIgnoreCase(normalized)
                || "zh-HK".equalsIgnoreCase(normalized)
                || "zh-Hant".equalsIgnoreCase(normalized)) {
            return "zh-TW";
        }
        return normalized;
    }
}
