package io.jam.llm;

/**
 * Standard routing tags for model profiles. Providers may also define custom tags; auto routing
 * only assigns meaning to the constants below.
 */
public final class ModelTags {

    /** Low latency, suited to simple questions. */
    public static final String FAST = "fast";
    /** Low cost, suited to high-volume or trivial turns. */
    public static final String CHEAP = "cheap";
    /** Strong multi-step reasoning. */
    public static final String REASONING = "reasoning";
    /** Alias for a strong model when reasoning is not the main concern. */
    public static final String STRONG = "strong";
    /** Reliable function/tool calling. */
    public static final String TOOL_USE = "tool-use";
    /** Large context window. */
    public static final String LONG_CONTEXT = "long-context";
    /** Accepts image input. */
    public static final String VISION = "vision";
    /** Good at code generation and analysis. */
    public static final String CODE = "code";
    /** General purpose fallback. */
    public static final String DEFAULT = "default";

    private ModelTags() {
    }
}
