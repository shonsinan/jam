package io.jam.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tool invocation requested by the executor.
 */
public record ToolCall(String name, Map<String, Object> arguments) {

    public ToolCall {
        arguments = arguments == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }
}
