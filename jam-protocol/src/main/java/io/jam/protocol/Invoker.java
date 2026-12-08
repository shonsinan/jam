package io.jam.protocol;

/**
 * Executable invocation target.
 */
public interface Invoker<T> {

    Class<T> getInterface();

    Result invoke(Invocation invocation);

    default void destroy() {
    }
}
