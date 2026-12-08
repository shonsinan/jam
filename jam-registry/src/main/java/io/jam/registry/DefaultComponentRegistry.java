package io.jam.registry;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread safe in-memory component registry.
 */
public class DefaultComponentRegistry implements ComponentRegistry {

    private final Map<String, ComponentDescriptor> descriptors = new ConcurrentHashMap<>();
    private final Map<String, Object> components = new ConcurrentHashMap<>();

    @Override
    public void register(ComponentDescriptor descriptor, Object component) {
        descriptors.put(descriptor.name(), descriptor);
        components.put(descriptor.name(), component);
    }

    @Override
    public Object get(String name) {
        return components.get(name);
    }

    @Override
    public <T> T get(String name, Class<T> type) {
        Object component = components.get(name);
        return type.isInstance(component) ? type.cast(component) : null;
    }

    @Override
    public List<ComponentDescriptor> descriptors() {
        return List.copyOf(descriptors.values());
    }

    @Override
    public Object remove(String name) {
        descriptors.remove(name);
        return components.remove(name);
    }
}
