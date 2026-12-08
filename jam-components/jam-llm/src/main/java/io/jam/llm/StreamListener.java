package io.jam.llm;

/**
 * Receives streamed tokens from a model.
 */
public interface StreamListener {

    void onToken(String token);

    default void onComplete() {
    }

    default void onError(Throwable error) {
    }
}
