package io.jam.bootstrap.lifecycle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks closable kernel resources and releases them in reverse registration order.
 */
public class LifecycleManager {

    private static final Logger LOG = LoggerFactory.getLogger(LifecycleManager.class);

    private final List<AutoCloseable> resources = new ArrayList<>();
    private boolean closed;

    public synchronized void register(AutoCloseable resource) {
        if (resource != null) {
            resources.add(resource);
        }
    }

    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (int i = resources.size() - 1; i >= 0; i--) {
            try {
                resources.get(i).close();
            } catch (Exception e) {
                LOG.warn("Failed to close resource {}", resources.get(i).getClass().getName(), e);
            }
        }
        resources.clear();
    }
}
