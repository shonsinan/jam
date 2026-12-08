package io.jam.capability.api;

import java.util.Map;

/**
 * A privileged action exposed by a capability. Unlike skills, actions run with a guarded
 * {@link AgentControl} and can therefore drive agent components.
 */
public interface CapabilityAction {

    String name();

    String description();

    default String parametersJson() {
        return "{\"type\":\"object\",\"properties\":{}}";
    }

    Object invoke(Map<String, Object> arguments, CapabilityContext context);
}
