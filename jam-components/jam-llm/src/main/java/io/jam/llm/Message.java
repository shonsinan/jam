package io.jam.llm;

import java.util.List;

/**
 * One chat message.
 */
public record Message(Role role, String content, String toolCallId, String toolName, List<ToolCall> toolCalls) {

    public Message {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static Message system(String content) {
        return new Message(Role.SYSTEM, content, null, null, List.of());
    }

    public static Message user(String content) {
        return new Message(Role.USER, content, null, null, List.of());
    }

    public static Message assistant(String content, List<ToolCall> toolCalls) {
        return new Message(Role.ASSISTANT, content, null, null, toolCalls);
    }

    public static Message tool(String toolCallId, String toolName, String content) {
        return new Message(Role.TOOL, content, toolCallId, toolName, List.of());
    }
}
