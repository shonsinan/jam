package io.jam.llm;

import io.jam.common.extension.SPI;

/**
 * A chat capable model instance. Implementations are created by an {@link LlmProvider}.
 */
@SPI
public interface ChatModel {

    ChatResponse chat(ChatRequest request);

    default void stream(ChatRequest request, StreamListener listener) {
        ChatResponse response = chat(request);
        if (response.content() != null) {
            listener.onToken(response.content());
        }
        listener.onComplete();
    }
}
