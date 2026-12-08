package io.jam.protocol.transport;

/**
 * Connected transport client.
 */
public interface Client extends AutoCloseable {

    Response execute(Request request);

    default void stream(Request request, StreamListener listener) {
        throw new UnsupportedOperationException("Streaming not supported by this transport");
    }

    @Override
    default void close() {
    }
}
