package io.jam.bootstrap.control;

import io.jam.agent.AgentDefinition;
import io.jam.agent.AgentResponse;
import io.jam.agent.AgentSession;
import io.jam.agent.DefaultAgentRuntime;
import io.jam.capability.api.AgentControl;
import io.jam.common.event.EventBus;
import io.jam.common.event.EventSubscriber;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.memory.MemoryRecord;
import io.jam.memory.MemoryStore;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolInvoker;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Real control plane handed to capabilities through the permission guard. Delegates to the agent
 * runtime, memory, model, tool and event components.
 */
public class DefaultAgentControl implements AgentControl {

    private final DefaultAgentRuntime runtime;
    private final MemoryStore memoryStore;
    private final ToolInvoker toolInvoker;
    private final ChatModel chatModel;
    private final EventBus eventBus;
    private final Map<String, AgentSession> sessions;
    private final List<AutoCloseable> hooks = new ArrayList<>();

    public DefaultAgentControl(DefaultAgentRuntime runtime, MemoryStore memoryStore, ToolInvoker toolInvoker,
                               ChatModel chatModel, EventBus eventBus, Map<String, AgentSession> sessions) {
        this.runtime = runtime;
        this.memoryStore = memoryStore;
        this.toolInvoker = toolInvoker;
        this.chatModel = chatModel;
        this.eventBus = eventBus;
        this.sessions = sessions;
    }

    @Override
    public AgentSession session(String sessionId) {
        return sessionId == null ? null : sessions.get(sessionId);
    }

    @Override
    public List<MemoryRecord> readMemory(String sessionId, int limit) {
        return memoryStore.load(sessionId, limit);
    }

    @Override
    public void writeMemory(MemoryRecord record) {
        memoryStore.append(record);
    }

    @Override
    public ChatResponse callModel(String sessionId, ChatRequest request) {
        return chatModel.chat(request);
    }

    @Override
    public ToolResult invokeTool(String toolName, Map<String, Object> arguments, String sessionId) {
        AgentSession session = sessionId == null ? null : sessions.get(sessionId);
        ToolPermission permission = session != null
                ? session.getToolPermission()
                : runtime.getDefinition().getToolPermission();
        return toolInvoker.invoke(toolName, arguments, ToolContext.of(sessionId, permission));
    }

    @Override
    public AutoCloseable subscribe(String topic, EventSubscriber subscriber) {
        return eventBus.subscribe(topic, subscriber);
    }

    @Override
    public AgentResponse runSubAgent(AgentDefinition definition, String input) {
        synchronized (runtime) {
            AgentDefinition previous = runtime.getDefinition();
            try {
                runtime.setDefinition(definition);
                AgentSession session = new AgentSession();
                sessions.put(session.getId(), session);
                return runtime.chat(session, io.jam.agent.AgentRequest.of(input));
            } finally {
                runtime.setDefinition(previous);
            }
        }
    }

    @Override
    public void registerHook(String topic, EventSubscriber subscriber) {
        hooks.add(eventBus.subscribe(topic, subscriber));
    }

    public void destroy() {
        for (AutoCloseable hook : hooks) {
            try {
                hook.close();
            } catch (Exception ignored) {
                // best effort
            }
        }
        hooks.clear();
    }
}
