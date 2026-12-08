package io.jam.tool;

/**
 * Tool description exposed to the model.
 */
public record ToolDescriptor(String name, String description, String parametersJson) {

    public ToolDescriptor {
        parametersJson = parametersJson == null ? "{}" : parametersJson;
    }

    public static ToolDescriptor of(String name, String description, String parametersJson) {
        return new ToolDescriptor(name, description, parametersJson);
    }
}
