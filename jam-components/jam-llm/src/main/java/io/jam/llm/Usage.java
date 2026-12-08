package io.jam.llm;

/**
 * Token usage reported by the provider.
 */
public record Usage(int promptTokens, int completionTokens) {

    public static Usage empty() {
        return new Usage(0, 0);
    }
}
