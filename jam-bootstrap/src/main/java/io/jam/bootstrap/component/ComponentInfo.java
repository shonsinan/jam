package io.jam.bootstrap.component;

import java.util.Collections;
import java.util.List;

/**
 * Read model of a component loaded into the running kernel. Used for startup verification,
 * introspection APIs and management UIs.
 */
public record ComponentInfo(
        String id,
        String name,
        String layer,
        String type,
        String implementation,
        boolean required,
        String status,
        List<String> features) {

    public ComponentInfo {
        features = features == null ? List.of() : Collections.unmodifiableList(List.copyOf(features));
    }

    public static ComponentInfo active(String id, String name, String layer, String type,
                                       Object implementation, boolean required, String... features) {
        return new ComponentInfo(id, name, layer, type,
                implementation == null ? "" : implementation.getClass().getName(),
                required, "active", List.of(features));
    }
}
