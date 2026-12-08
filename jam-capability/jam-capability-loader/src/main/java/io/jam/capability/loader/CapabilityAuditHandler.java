package io.jam.capability.loader;

import io.jam.monitor.audit.AuditEvent;
import io.jam.monitor.audit.AuditSink;

/**
 * Emits capability audit records. Auditing must never break the capability call itself.
 */
public class CapabilityAuditHandler {

    private final AuditSink sink;

    public CapabilityAuditHandler(AuditSink sink) {
        this.sink = sink;
    }

    public void allow(String capabilityId, String action, String permission, String target,
                      String sessionId, long latencyMs) {
        emit(new AuditEvent(capabilityId, action, permission, target, AuditEvent.Decision.ALLOW,
                null, sessionId, System.currentTimeMillis(), latencyMs, null));
    }

    public void deny(String capabilityId, String action, String permission, String target,
                     String sessionId, String error) {
        emit(new AuditEvent(capabilityId, action, permission, target, AuditEvent.Decision.DENY,
                null, sessionId, System.currentTimeMillis(), 0L, error));
    }

    public void failure(String capabilityId, String action, String permission, String target,
                        String sessionId, long latencyMs, String error) {
        emit(new AuditEvent(capabilityId, action, permission, target, AuditEvent.Decision.ALLOW,
                null, sessionId, System.currentTimeMillis(), latencyMs, error));
    }

    private void emit(AuditEvent event) {
        if (sink == null) {
            return;
        }
        try {
            sink.sink(event);
        } catch (RuntimeException ignored) {
            // auditing is best effort
        }
    }
}
