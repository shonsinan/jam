package io.jam.tool;

/**
 * Tool contract exposed to the model plus invocation-side safety metadata. Existing three-argument
 * callers remain read-only and non-idempotent unless they explicitly declare otherwise.
 */
public record ToolDescriptor(String name, String description, String parametersJson,
        ToolDescription descriptionTemplate, ToolPermission permission, boolean idempotent) {

    public ToolDescriptor {
        parametersJson = parametersJson == null ? "{}" : parametersJson;
        permission = permission == null ? ToolPermission.READ : permission;
        if (descriptionTemplate != null) {
            if (description != null && !description.isBlank()) {
                throw new IllegalArgumentException(
                        "Tool description must come from either text or the six-section template, not both");
            }
            description = descriptionTemplate.render();
        } else {
            description = description == null ? "" : description;
        }
    }

    /** Backwards-compatible read-only tool declaration. */
    public ToolDescriptor(String name, String description, String parametersJson) {
        this(name, description, parametersJson, null, ToolPermission.READ, false);
    }

    public static ToolDescriptor of(String name, String description, String parametersJson) {
        return new ToolDescriptor(name, description, parametersJson);
    }

    public static ToolDescriptor of(String name, String description, String parametersJson,
            ToolPermission permission, boolean idempotent) {
        return new ToolDescriptor(name, description, parametersJson, null, permission, idempotent);
    }

    public static ToolDescriptor structured(String name, ToolDescription description,
            String parametersJson, ToolPermission permission, boolean idempotent) {
        return new ToolDescriptor(name, null, parametersJson, description, permission, idempotent);
    }
}
