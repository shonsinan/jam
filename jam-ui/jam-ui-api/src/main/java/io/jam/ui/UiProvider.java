package io.jam.ui;

import io.jam.common.extension.SPI;

/**
 * UI component extension point. Implementations: {@code html} (HTTP server) and {@code desktop}
 * (JavaFX).
 */
@SPI
public interface UiProvider {

    String name();

    void start(UiContext context, UiOptions options);

    default void stop() {
    }
}
