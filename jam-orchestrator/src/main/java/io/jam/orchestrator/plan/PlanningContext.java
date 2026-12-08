package io.jam.orchestrator.plan;

import io.jam.llm.Message;
import io.jam.tool.ToolDescriptor;

import java.util.List;

/**
 * Input for planning.
 */
public record PlanningContext(
        String sessionId,
        String objective,
        List<Message> messages,
        List<ToolDescriptor> tools) {

    public PlanningContext {
        messages = messages == null ? List.of() : List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }
}
