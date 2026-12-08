package io.jam.common.lifecycle;

/**
 * Optional lifecycle contract for extensions and kernel components.
 */
public interface Lifecycle {

    default void initialize() {
    }

    default void destroy() {
    }
}
