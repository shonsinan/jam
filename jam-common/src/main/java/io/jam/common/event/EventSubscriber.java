package io.jam.common.event;

/**
 * Receives events from the kernel event bus.
 */
@FunctionalInterface
public interface EventSubscriber {

    void onEvent(AgentEvent event);
}
