package io.jam.logic.context;

import io.jam.llm.Message;

import java.util.List;

/**
 * Context prepared for a model call.
 */
public record ManagedContext(List<Message> messages, int memoryUsed, boolean trimmed) {

    public ManagedContext {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
