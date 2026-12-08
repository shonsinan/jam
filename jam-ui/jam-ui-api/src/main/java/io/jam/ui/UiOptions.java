package io.jam.ui;

/**
 * Options passed to a UI provider when it starts.
 */
public record UiOptions(String host, int port) {

    public UiOptions {
        host = host == null || host.isBlank() ? "127.0.0.1" : host;
    }
}
