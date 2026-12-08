package io.jam.llm;

/**
 * Tool call requested by the model.
 */
public record ToolCall(String id, String name, String arguments) {

    public static ToolCall of(String id, String name, String arguments) {
        return new ToolCall(id, name, arguments);
    }
}
