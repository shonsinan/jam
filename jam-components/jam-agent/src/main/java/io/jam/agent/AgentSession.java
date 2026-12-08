package io.jam.agent;

import io.jam.llm.Message;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Conversation session state.
 */
public class AgentSession {

    private final String id;
    private final long createdAt;
    private final Map<String, Object> state = new ConcurrentHashMap<>();
    private final List<Message> history = new CopyOnWriteArrayList<>();

    public AgentSession() {
        this(UUID.randomUUID().toString());
    }

    public AgentSession(String id) {
        this.id = id;
        this.createdAt = System.currentTimeMillis();
    }

    public String getId() {
        return id;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public Map<String, Object> getState() {
        return state;
    }

    public List<Message> getHistory() {
        return history;
    }
}
