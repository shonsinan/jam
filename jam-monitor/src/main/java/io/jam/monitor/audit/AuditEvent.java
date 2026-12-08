package io.jam.monitor.audit;

/**
 * Immutable audit record produced by the capability guard and interceptors.
 */
public record AuditEvent(
        String capabilityId,
        String action,
        String permission,
        String target,
        Decision decision,
        String traceId,
        String sessionId,
        long timestamp,
        long latencyMs,
        String error) {

    public enum Decision {
        ALLOW,
        DENY
    }

    public static AuditEvent allow(String capabilityId, String action, String permission,
                                   String target, String sessionId, long latencyMs) {
        return new AuditEvent(capabilityId, action, permission, target, Decision.ALLOW,
                null, sessionId, System.currentTimeMillis(), latencyMs, null);
    }

    public static AuditEvent deny(String capabilityId, String action, String permission,
                                  String target, String sessionId, String error) {
        return new AuditEvent(capabilityId, action, permission, target, Decision.DENY,
                null, sessionId, System.currentTimeMillis(), 0L, error);
    }
}
