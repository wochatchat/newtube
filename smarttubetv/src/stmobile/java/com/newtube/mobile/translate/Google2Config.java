package com.newtube.mobile.translate;

/** Shared public configuration used by Google's translateHtml web client. */
final class Google2Config {
    static final String ENDPOINT = "https://translate-pa.googleapis.com/v1/translateHtml";

    // This is a public shared client credential from Kiss Translator's published preset.
    // It is intentionally kept out of logs, diagnostics, preferences, and documentation.
    static final String API_KEY = "AIzaSyATBXajvzQLTDHEQbcpq0Ihe0vWDHmO520";

    private Google2Config() {
    }
}
