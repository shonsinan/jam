package io.jam.capability.api;

import io.jam.common.event.AgentEvent;
import io.jam.common.extension.SPI;

import java.util.List;

/**
 * Private capability plugin. Capabilities may react to events, expose privileged actions and drive
 * the agent through {@link AgentControl}.
 */
@SPI
public interface AgentCapability {

    String id();

    default void initialize(CapabilityContext context) {
    }

    default void onEvent(AgentEvent event, CapabilityContext context) {
    }

    default List<CapabilityAction> actions() {
        return List.of();
    }

    default void destroy() {
    }
}
