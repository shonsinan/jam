package io.jam.registry;

/**
 * Observer notified when components are registered or removed.
 */
public interface RegistryListener {

    default void onRegister(ComponentDescriptor descriptor) {
    }

    default void onRemove(ComponentDescriptor descriptor) {
    }
}
