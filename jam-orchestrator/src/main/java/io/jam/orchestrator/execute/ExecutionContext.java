package io.jam.orchestrator.execute;

import io.jam.llm.ChatModel;
import io.jam.llm.Message;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolInvoker;
import io.jam.tool.ToolPermission;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything an executor needs to run a step.
 *
 * @param memoryScope  the effective memory scope for this turn (e.g. {@code "user-alice"});
 *                     passed to tools via {@link io.jam.tool.ToolContext} attributes so that
 *                     memory tools default to the correct per-user scope
 * @param sandboxAttrs extra attributes passed to {@link io.jam.tool.ToolContext}, such as
 *                     {@code sandbox.level} and {@code sandbox.workspaceDir}
 * @param toolPermission maximum tool permission level granted to this invocation
 */
public record ExecutionContext(
        String sessionId,
        List<Message> messages,
        List<ToolDescriptor> tools,
        ToolInvoker toolInvoker,
        ChatModel model,
        String memoryScope,
        Map<String, Object> sandboxAttrs,
        ToolPermission toolPermission) {

    public ExecutionContext {
        messages = messages == null ? List.of() : List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
        memoryScope = memoryScope == null ? "" : memoryScope;
        sandboxAttrs = sandboxAttrs == null ? Map.of() : Map.copyOf(sandboxAttrs);
        toolPermission = toolPermission == null ? ToolPermission.READ : toolPermission;
    }

    /** Backwards-compatible constructor using the secure read-only permission ceiling. */
    public ExecutionContext(String sessionId, List<Message> messages, List<ToolDescriptor> tools,
            ToolInvoker toolInvoker, ChatModel model, String memoryScope,
            Map<String, Object> sandboxAttrs) {
        this(sessionId, messages, tools, toolInvoker, model, memoryScope, sandboxAttrs,
                ToolPermission.READ);
    }

    /** Backwards-compatible constructor without sandbox attrs. */
    public ExecutionContext(String sessionId, List<Message> messages, List<ToolDescriptor> tools,
            ToolInvoker toolInvoker, ChatModel model, String memoryScope) {
        this(sessionId, messages, tools, toolInvoker, model, memoryScope, Map.of());
    }

    /** Backwards-compatible constructor without memory scope and sandbox attrs. */
    public ExecutionContext(String sessionId, List<Message> messages, List<ToolDescriptor> tools,
            ToolInvoker toolInvoker, ChatModel model) {
        this(sessionId, messages, tools, toolInvoker, model, "", Map.of());
    }
}
