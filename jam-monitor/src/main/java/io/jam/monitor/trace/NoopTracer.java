package io.jam.monitor.trace;

/**
 * No-op tracer.
 */
public class NoopTracer implements Tracer {

    @Override
    public String startSpan(String name) {
        return "noop";
    }
}
