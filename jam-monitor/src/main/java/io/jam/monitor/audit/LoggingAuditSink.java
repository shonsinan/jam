package io.jam.monitor.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes audit events to a dedicated logger so they can be routed separately from application logs.
 */
public class LoggingAuditSink implements AuditSink {

    private static final Logger AUDIT = LoggerFactory.getLogger("io.jam.audit");

    @Override
    public void sink(AuditEvent event) {
        AUDIT.info("AUDIT decision={} capability={} action={} permission={} target={} session={} cost={}ms error={}",
                event.decision(),
                event.capabilityId(),
                event.action(),
                event.permission(),
                event.target(),
                event.sessionId(),
                event.latencyMs(),
                event.error());
    }
}
