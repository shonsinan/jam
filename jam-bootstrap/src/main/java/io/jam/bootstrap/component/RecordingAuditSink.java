package io.jam.bootstrap.component;

import io.jam.monitor.audit.AuditEvent;
import io.jam.monitor.audit.AuditSink;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Audit sink that keeps a bounded in-memory history for management UIs and still forwards every
 * event to the configured sink.
 */
public class RecordingAuditSink implements AuditSink {

    private static final int CAPACITY = 200;

    private final AuditSink delegate;
    private final Deque<AuditEvent> events = new ConcurrentLinkedDeque<>();

    public RecordingAuditSink(AuditSink delegate) {
        this.delegate = delegate;
    }

    @Override
    public void sink(AuditEvent event) {
        if (event == null) {
            return;
        }
        events.addLast(event);
        while (events.size() > CAPACITY) {
            events.pollFirst();
        }
        if (delegate != null) {
            delegate.sink(event);
        }
    }

    public List<AuditEvent> recent(int limit) {
        int size = limit <= 0 ? events.size() : limit;
        List<AuditEvent> snapshot = new ArrayList<>(events);
        int from = Math.max(0, snapshot.size() - size);
        return List.copyOf(snapshot.subList(from, snapshot.size()));
    }
}
