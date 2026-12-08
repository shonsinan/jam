package io.jam.registry;

import java.util.List;

/**
 * Registry of assembled components. Provides introspection over what the kernel wired.
 */
public interface ComponentRegistry {

    void register(ComponentDescriptor descriptor, Object component);

    Object get(String name);

    <T> T get(String name, Class<T> type);

    List<ComponentDescriptor> descriptors();

    Object remove(String name);
}
