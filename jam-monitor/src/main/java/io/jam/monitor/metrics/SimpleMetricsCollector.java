package io.jam.monitor.metrics;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Simple in-process counters and value accumulators.
 */
public class SimpleMetricsCollector implements MetricsCollector {

    private final Map<String, LongAdder> counters = new ConcurrentHashMap<>();
    private final Map<String, LongAdder> values = new ConcurrentHashMap<>();

    @Override
    public void increment(String name) {
        counters.computeIfAbsent(name, key -> new LongAdder()).increment();
    }

    @Override
    public void record(String name, long value) {
        values.computeIfAbsent(name, key -> new LongAdder()).add(value);
    }

    public long count(String name) {
        LongAdder adder = counters.get(name);
        return adder == null ? 0L : adder.sum();
    }

    public long total(String name) {
        LongAdder adder = values.get(name);
        return adder == null ? 0L : adder.sum();
    }

    @Override
    public void destroy() {
        counters.clear();
        values.clear();
    }
}
