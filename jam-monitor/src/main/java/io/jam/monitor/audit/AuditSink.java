package io.jam.monitor.audit;

import io.jam.common.extension.SPI;

/**
 * Destination of audit events. Replaceable extension point.
 */
@SPI("logging")
public interface AuditSink {

    void sink(AuditEvent event);
}
