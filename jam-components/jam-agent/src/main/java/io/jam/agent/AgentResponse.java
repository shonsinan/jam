package io.jam.agent;

import io.jam.llm.Message;

import java.util.List;

/**
 * Agent response.
 */
public record AgentResponse(
        String sessionId,
        String content,
        List<Message> messages,
        int steps,
        String finishReason) {

    public AgentResponse {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
