package io.jam.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Restricted context passed to tools. Deliberately does not expose the privileged agent control
 * plane: tools are passive capabilities.
 */
public record ToolContext(String sessionId, Map<String, Object> attributes,
        ToolPermission permission) {

    public ToolContext {
        attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        permission = permission == null ? ToolPermission.READ : permission;
    }

    /** Backwards-compatible context with the secure read-only default permission ceiling. */
    public ToolContext(String sessionId, Map<String, Object> attributes) {
        this(sessionId, attributes, ToolPermission.READ);
    }

    public static ToolContext of(String sessionId) {
        return new ToolContext(sessionId, Collections.emptyMap());
    }

    public static ToolContext of(String sessionId, ToolPermission permission) {
        return new ToolContext(sessionId, Collections.emptyMap(), permission);
    }
}
