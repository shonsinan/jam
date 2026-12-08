package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Model configuration binds to a provider extension.
 */
public class ModelConfig {

    /** Profile id used by auto routing and {@code routing.fallback}; blank derives one. */
    public String id = "";
    public String provider = "mock";
    public String name = "mock-echo";
    public double temperature = 0.2;
    public int maxTokens = 2048;
    public String baseUrl = "";
    public String apiKey = "";
    /**
     * Routing tags, see {@code io.jam.llm.ModelTags}: fast, cheap, reasoning, strong, tool-use,
     * long-context, vision, code, default.
     */
    public List<String> tags = new ArrayList<>();
    /** Approximate context window in tokens; 0 means unknown and is never filtered out. */
    public int contextWindow = 0;
    /** Higher wins when auto routing scores are equal. */
    public int priority = 0;
}
