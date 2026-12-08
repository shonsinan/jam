package io.jam.tool;

/**
 * Normalized tool result.
 */
public record ToolResult(boolean success, String content, String error) {

    public static ToolResult ok(String content) {
        return new ToolResult(true, content, null);
    }

    public static ToolResult error(String error) {
        return new ToolResult(false, null, error);
    }
}
