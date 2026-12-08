package io.jam.common.event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Event published on the kernel event bus. Capabilities and interceptors subscribe to topics.
 */
public final class AgentEvent {

    public static final String ALL = "*";

    private final String topic;
    private final String sessionId;
    private final Object payload;
    private final Map<String, Object> attributes;
    private final long timestamp;

    public AgentEvent(String topic, String sessionId, Object payload, Map<String, Object> attributes) {
        this.topic = topic;
        this.sessionId = sessionId;
        this.payload = payload;
        this.attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        this.timestamp = System.currentTimeMillis();
    }

    public static AgentEvent of(String topic, String sessionId, Object payload) {
        return new AgentEvent(topic, sessionId, payload, Collections.emptyMap());
    }

    public String getTopic() {
        return topic;
    }

    public String getSessionId() {
        return sessionId;
    }

    public Object getPayload() {
        return payload;
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public String toString() {
        return "AgentEvent{topic='" + topic + "', sessionId='" + sessionId + "', payload=" + payload + '}';
    }
}
