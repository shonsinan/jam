package io.jam.llm;

/**
 * Token usage reported by the provider, normalized to four fields (OpenTelemetry GenAI
 * convention): prompt = new input excluding any cache reads; cache read/creation are
 * reported separately because their price differs from fresh input (cache reads are
 * typically ~0.1x the input price).
 */
public record Usage(int promptTokens, int completionTokens, int cacheReadTokens, int cacheCreationTokens) {

    /** Backward-compatible two-field construction: no cache usage. */
    public Usage(int promptTokens, int completionTokens) {
        this(promptTokens, completionTokens, 0, 0);
    }

    public static Usage empty() {
        return new Usage(0, 0, 0, 0);
    }

    /** Total input tokens actually processed (fresh input + cache reads). */
    public int totalInputTokens() {
        return promptTokens + cacheReadTokens;
    }
}
