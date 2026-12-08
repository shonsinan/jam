package io.jam.protocol;

import io.jam.common.url.JamURL;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-process protocol backed by exported invokers.
 */
public class LocalProtocol implements Protocol {

    private final Map<Class<?>, Invoker<?>> exporters = new ConcurrentHashMap<>();

    @Override
    @SuppressWarnings("unchecked")
    public <T> Invoker<T> refer(Class<T> type, JamURL url) {
        Invoker<?> invoker = exporters.get(type);
        if (invoker == null) {
            throw new RpcException("No local exporter registered for " + type.getName());
        }
        return (Invoker<T>) invoker;
    }

    @Override
    public <T> void export(Class<T> type, Invoker<T> invoker) {
        exporters.put(type, invoker);
    }

    @Override
    public void destroy() {
        exporters.values().forEach(Invoker::destroy);
        exporters.clear();
    }
}
