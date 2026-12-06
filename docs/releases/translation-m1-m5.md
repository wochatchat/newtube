# Translation feature M1–M5

This change set adds optional on-device UI translation for the mobile app.

## User-facing changes

- Video titles can be translated in feeds, lists, search results and channel cards.
- Comments can be translated one at a time or in batches for the comments currently loaded.
- Original comments remain visible for comparison. Links, timestamps, mentions and bold spans are restored when the translation provider preserves the protected markers; otherwise the complete original comment is shown safely.
- Video descriptions are translated when the watch page description is expanded.
- Translation settings support the built-in Google, Microsoft Edge, Volcengine and Google2 providers. See [the provider reference](../translation-providers.md) for protocol and reuse notes.
- Translation results use a persistent cache and request de-duplication.

## Reliability

- Translation requests use a dedicated OkHttp client.
- HTTP 429 and 5xx responses are retried up to three times with backoff.
- Batch requests are split at 20 texts or 12,000 characters.
- Individual texts longer than 4,500 characters are split at a newline or space and joined after translation.
- Failed requests fall back to the original text and the current engine status is visible in Translation settings.

## Known limitation

The mobile channel page currently receives channel sections and videos but no channel About/description field. Channel description translation remains pending a data-layer field and callback.
