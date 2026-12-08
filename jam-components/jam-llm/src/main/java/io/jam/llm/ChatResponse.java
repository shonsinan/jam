package io.jam.llm;

import java.util.List;

/**
 * Model response.
 */
public record ChatResponse(String content, List<ToolCall> toolCalls, String finishReason, Usage usage) {

    public ChatResponse {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        usage = usage == null ? Usage.empty() : usage;
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }

    public static ChatResponse text(String content) {
        return new ChatResponse(content, List.of(), "stop", Usage.empty());
    }

    public static ChatResponse toolCalls(List<ToolCall> toolCalls) {
        return new ChatResponse(null, toolCalls, "tool_calls", Usage.empty());
    }
}
