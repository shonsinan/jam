package io.jam.tool;

/**
 * Executable tool.
 */
public interface Tool {

    ToolDescriptor descriptor();

    /**
     * UI declaration used by the UI to render this tool as a feature. Returning {@code null} means
     * the tool is not surfaced separately; it stays available whenever it is registered.
     */
    default ToolUi ui() {
        return null;
    }

    ToolResult call(ToolCall call, ToolContext context);
}
