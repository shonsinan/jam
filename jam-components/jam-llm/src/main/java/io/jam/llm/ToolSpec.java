package io.jam.llm;

/**
 * Tool description passed to the model.
 */
public record ToolSpec(String name, String description, String parametersJson) {

    public static ToolSpec of(String name, String description, String parametersJson) {
        return new ToolSpec(name, description, parametersJson == null ? "{}" : parametersJson);
    }
}
