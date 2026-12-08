package io.jam.ui;

import java.util.Collections;
import java.util.List;

/**
 * Read model of a loaded private capability.
 */
public record UiCapability(
        String id,
        String name,
        String version,
        List<String> permissions,
        List<String> actions,
        List<String> hooks) {

    public UiCapability {
        permissions = permissions == null ? List.of() : Collections.unmodifiableList(permissions);
        actions = actions == null ? List.of() : Collections.unmodifiableList(actions);
        hooks = hooks == null ? List.of() : Collections.unmodifiableList(hooks);
    }
}
