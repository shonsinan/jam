package io.jam.protocol.transport;

import io.jam.common.extension.SPI;
import io.jam.common.url.JamURL;

/**
 * Transport extension point (HTTP by default).
 */
@SPI("http")
public interface Transport {

    Client connect(JamURL url);

    default void destroy() {
    }
}
