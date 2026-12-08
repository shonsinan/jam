package io.jam.monitor.trace;

import io.jam.common.extension.SPI;

/**
 * Minimal tracing abstraction.
 */
@SPI("noop")
public interface Tracer {

    String startSpan(String name);

    default void endSpan(String spanId, Throwable error) {
    }
}
