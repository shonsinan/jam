package io.jam.protocol;

import io.jam.common.extension.SPI;
import io.jam.common.url.JamURL;

/**
 * Unified invocation protocol. Local by default, remote implementations can be plugged in.
 */
@SPI("local")
public interface Protocol {

    <T> Invoker<T> refer(Class<T> type, JamURL url);

    <T> void export(Class<T> type, Invoker<T> invoker);

    default void destroy() {
    }
}
