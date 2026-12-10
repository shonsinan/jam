package io.jam.tool;

/**
 * Normalized tool result. {@code suggestion} tells the model how to recover; {@code detail} keeps
 * diagnostic information for people and observability instead of mixing it into recovery guidance.
 */
public record ToolResult(boolean success, String content, String error,
        String suggestion, String detail) {

    /** Backwards-compatible result constructor. */
    public ToolResult(boolean success, String content, String error) {
        this(success, content, error, null, null);
    }

    public static ToolResult ok(String content) {
        return new ToolResult(true, content, null, null, null);
    }

    public static ToolResult error(String error) {
        return error(error, null, null);
    }

    public static ToolResult error(String error, String suggestion) {
        return error(error, suggestion, null);
    }

    public static ToolResult error(String error, String suggestion, String detail) {
        return new ToolResult(false, null, error, suggestion, detail);
    }

    /** Error text fed back to the model; human-only diagnostics stay in {@link #detail()}. */
    public String recoveryText() {
        if (success) {
            return content;
        }
        return suggestion == null || suggestion.isBlank()
                ? error
                : error + "\nSuggestion: " + suggestion;
    }
}
