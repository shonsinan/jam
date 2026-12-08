package io.jam.ui;

/**
 * Audit record exposed to the management UI.
 */
public record UiAudit(
        String decision,
        String capabilityId,
        String action,
        String permission,
        String target,
        long timestamp,
        String error) {
}
