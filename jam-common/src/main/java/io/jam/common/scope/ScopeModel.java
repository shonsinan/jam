package io.jam.common.scope;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight scope that carries named attributes. Extension instances are held per module by the
 * assembler, which lets multiple agents coexist in one JVM.
 */
public class ScopeModel {

    private final String name;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();

    public ScopeModel(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public Map<String, Object> getAttributes() {
        return Collections.unmodifiableMap(attributes);
    }

    public Object getAttribute(String key) {
        return attributes.get(key);
    }

    public void setAttribute(String key, Object value) {
        attributes.put(key, value);
    }

    public void destroy() {
        attributes.clear();
    }
}
