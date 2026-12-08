package io.jam.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Describes a registered kernel component or extension.
 */
public record ComponentDescriptor(
        String name,
        String type,
        String className,
        Map<String, String> attributes) {

    public ComponentDescriptor {
        attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static ComponentDescriptor of(String name, String type, String className) {
        return new ComponentDescriptor(name, type, className, Collections.emptyMap());
    }
}
