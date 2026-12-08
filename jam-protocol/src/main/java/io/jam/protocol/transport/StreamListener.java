package io.jam.protocol.transport;

/**
 * Receives streaming chunks (SSE or line based).
 */
public interface StreamListener {

    void onData(String chunk);

    default void onComplete() {
    }

    default void onError(Throwable error) {
    }
}
