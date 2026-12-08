package io.jam.llm;

/**
 * Options used to create a chat model.
 */
public record ModelOptions(
        String provider,
        String model,
        double temperature,
        int maxTokens,
        String baseUrl,
        String apiKey) {

    public ModelOptions {
        provider = provider == null || provider.isEmpty() ? "mock" : provider;
        model = model == null || model.isEmpty() ? "mock-echo" : model;
        maxTokens = maxTokens <= 0 ? 2048 : maxTokens;
    }

    public static ModelOptions mock() {
        return new ModelOptions("mock", "mock-echo", 0.2, 2048, "", "");
    }
}
