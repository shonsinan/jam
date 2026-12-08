package io.jam.capability.loader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of loaded capabilities.
 */
public class CapabilityRegistry {

    private final Map<String, LoadedCapability> capabilities = new ConcurrentHashMap<>();

    public void register(LoadedCapability capability) {
        capabilities.put(capability.manifest().id, capability);
    }

    public LoadedCapability get(String id) {
        return capabilities.get(id);
    }

    public LoadedCapability remove(String id) {
        return capabilities.remove(id);
    }

    public List<LoadedCapability> list() {
        return new ArrayList<>(capabilities.values());
    }

    public boolean contains(String id) {
        return capabilities.containsKey(id);
    }
}
