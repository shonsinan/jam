package io.jam.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Restricted context passed to tools. Deliberately does not expose the privileged agent control
 * plane: tools are passive capabilities.
 */
public record ToolContext(String sessionId, Map<String, Object> attributes) {

    public ToolContext {
        attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static ToolContext of(String sessionId) {
        return new ToolContext(sessionId, Collections.emptyMap());
    }
}
