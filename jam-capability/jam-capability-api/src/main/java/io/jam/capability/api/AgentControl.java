package io.jam.capability.api;

import io.jam.agent.AgentDefinition;
import io.jam.agent.AgentResponse;
import io.jam.agent.AgentSession;
import io.jam.common.event.EventSubscriber;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.memory.MemoryRecord;
import io.jam.tool.ToolResult;

import java.util.List;
import java.util.Map;

/**
 * Privileged control plane handed to private capabilities. Every method is guarded by a declared
 * permission and audited.
 */
public interface AgentControl {

    @RequiresPermission(CapabilityPermission.SESSION_READ)
    AgentSession session(String sessionId);

    @RequiresPermission(CapabilityPermission.MEMORY_READ)
    List<MemoryRecord> readMemory(String sessionId, int limit);

    @RequiresPermission(CapabilityPermission.MEMORY_WRITE)
    void writeMemory(MemoryRecord record);

    @RequiresPermission(CapabilityPermission.MODEL_CALL)
    ChatResponse callModel(String sessionId, ChatRequest request);

    @RequiresPermission(CapabilityPermission.TOOL_INVOKE)
    ToolResult invokeTool(@PermissionArg(0) String toolName, Map<String, Object> arguments, String sessionId);

    @RequiresPermission(CapabilityPermission.EVENT_SUBSCRIBE)
    AutoCloseable subscribe(String topic, EventSubscriber subscriber);

    @RequiresPermission(CapabilityPermission.SUBAGENT_SPAWN)
    AgentResponse runSubAgent(AgentDefinition definition, String input);

    @RequiresPermission(CapabilityPermission.HOOK_REGISTER)
    void registerHook(String topic, EventSubscriber subscriber);
}
