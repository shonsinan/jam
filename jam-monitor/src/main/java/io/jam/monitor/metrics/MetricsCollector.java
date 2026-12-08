package io.jam.monitor.metrics;

import io.jam.common.extension.SPI;

/**
 * Metrics collector extension point.
 */
@SPI("simple")
public interface MetricsCollector {

    default void increment(String name) {
    }

    default void record(String name, long value) {
    }

    default void destroy() {
    }
}
