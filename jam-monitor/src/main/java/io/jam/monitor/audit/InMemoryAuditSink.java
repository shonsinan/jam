package io.jam.monitor.audit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory audit sink used by tests and demos to assert decisions.
 */
public class InMemoryAuditSink implements AuditSink {

    private final List<AuditEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void sink(AuditEvent event) {
        events.add(event);
    }

    public List<AuditEvent> getEvents() {
        return List.copyOf(events);
    }

    public void clear() {
        events.clear();
    }
}
