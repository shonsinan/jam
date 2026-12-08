package io.jam.common.event;

/**
 * Kernel event bus used to decouple the agent loop from capabilities and observers.
 */
public interface EventBus {

    void publish(AgentEvent event);

    /**
     * Subscribes to a topic. Use {@link AgentEvent#ALL} to receive every event.
     *
     * @return handle that removes the subscription when closed
     */
    AutoCloseable subscribe(String topic, EventSubscriber subscriber);

    void destroy();
}
