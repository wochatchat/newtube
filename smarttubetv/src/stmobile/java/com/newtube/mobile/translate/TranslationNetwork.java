package com.newtube.mobile.translate;

import androidx.annotation.NonNull;

import java.io.IOException;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Small retry policy shared by translation providers. */
final class TranslationNetwork {
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 300L;

    private TranslationNetwork() {
    }

    static Response execute(@NonNull OkHttpClient client, @NonNull Request request) throws IOException {
        IOException lastError = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                Response response = client.newCall(request).execute();
                if (!isRetryable(response.code()) || attempt == MAX_ATTEMPTS - 1) {
                    return response;
                }
                response.close();
            } catch (IOException error) {
                lastError = error;
                if (attempt == MAX_ATTEMPTS - 1) {
                    throw error;
                }
            }
            try {
                Thread.sleep(RETRY_DELAY_MS * (attempt + 1));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("translation retry interrupted", interrupted);
            }
        }
        throw lastError != null ? lastError : new IOException("translation request failed");
    }

    private static boolean isRetryable(int code) {
        return code == 429 || code >= 500 && code <= 599;
    }
}
