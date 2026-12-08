package io.jam.common.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Simple in-process event bus.
 */
public class DefaultEventBus implements EventBus {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultEventBus.class);

    private final ConcurrentMap<String, CopyOnWriteArrayList<EventSubscriber>> subscribers =
            new ConcurrentHashMap<>();

    @Override
    public void publish(AgentEvent event) {
        dispatch(event.getTopic(), event);
        if (!AgentEvent.ALL.equals(event.getTopic())) {
            dispatch(AgentEvent.ALL, event);
        }
    }

    private void dispatch(String topic, AgentEvent event) {
        List<EventSubscriber> list = subscribers.get(topic);
        if (list == null) {
            return;
        }
        for (EventSubscriber subscriber : list) {
            try {
                subscriber.onEvent(event);
            } catch (Exception e) {
                LOG.warn("Event subscriber failed on topic {}", topic, e);
            }
        }
    }

    @Override
    public AutoCloseable subscribe(String topic, EventSubscriber subscriber) {
        CopyOnWriteArrayList<EventSubscriber> list =
                subscribers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>());
        list.add(subscriber);
        return () -> list.remove(subscriber);
    }

    @Override
    public void destroy() {
        subscribers.clear();
    }
}
