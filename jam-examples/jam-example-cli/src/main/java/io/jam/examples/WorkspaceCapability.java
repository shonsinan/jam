package io.jam.examples;

import io.jam.agent.AgentSession;
import io.jam.capability.api.AgentCapability;
import io.jam.capability.api.AgentControl;
import io.jam.capability.api.CapabilityAction;
import io.jam.capability.api.CapabilityContext;
import io.jam.common.event.AgentEvent;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.memory.MemoryRecord;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Demo private capability. Unlike a skill, it holds a guarded {@link AgentControl} and can drive
 * agent components: read sessions, read/write memory, call the model and expose a privileged action.
 */
public class WorkspaceCapability implements AgentCapability {

    private static final String SESSION_START = "session.start";
    private static final String SESSION_END = "session.end";

    private CapabilityContext context;

    @Override
    public String id() {
        return "workspace";
    }

    @Override
    public void initialize(CapabilityContext context) {
        this.context = context;
    }

    @Override
    public void onEvent(AgentEvent event, CapabilityContext capabilityContext) {
        if (SESSION_START.equals(event.getTopic())) {
            onSessionStart(event.getSessionId());
        } else if (SESSION_END.equals(event.getTopic())) {
            onSessionEnd(event.getSessionId());
        }
    }

    private void onSessionStart(String sessionId) {
        AgentControl control = context.control();
        control.writeMemory(MemoryRecord.of(UUID.randomUUID().toString(), sessionId,
                "system", "workspace: session started"));
    }

    private void onSessionEnd(String sessionId) {
        AgentControl control = context.control();
        List<MemoryRecord> memories = control.readMemory(sessionId, 20);
        ChatResponse summary = control.callModel(sessionId, ChatRequest.builder()
                .addMessage(Message.user("请用一句话总结本次会话，共 " + memories.size() + " 条记忆"))
                .build());
        control.writeMemory(MemoryRecord.of(UUID.randomUUID().toString(), sessionId,
                "system", "workspace summary: " + summary.content()));
    }

    @Override
    public List<CapabilityAction> actions() {
        return List.of(new SummarizeWorkspaceAction());
    }

    /**
     * Privileged action exposed to the capability host. It reads the session, reads memory and calls
     * the model, all permission checked by the control guard.
     */
    private final class SummarizeWorkspaceAction implements CapabilityAction {

        @Override
        public String name() {
            return "summarizeWorkspace";
        }

        @Override
        public String description() {
            return "Summarize the current workspace session using memory and the model";
        }

        @Override
        public String parametersJson() {
            return """
                    {"type":"object","properties":{"sessionId":{"type":"string","description":"session id","default":"default"}}}
                    """;
        }

        @Override
        public Object invoke(Map<String, Object> arguments, CapabilityContext capabilityContext) {
            String sessionId = String.valueOf(arguments.getOrDefault("sessionId", "default"));
            AgentControl control = capabilityContext.control();
            AgentSession session = control.session(sessionId);
            List<MemoryRecord> memories = control.readMemory(sessionId, 20);
            int historySize = session == null ? 0 : session.getHistory().size();
            ChatResponse response = control.callModel(sessionId, ChatRequest.builder()
                    .addMessage(Message.user("简要总结工作区：记忆 " + memories.size()
                            + " 条，会话历史 " + historySize + " 条"))
                    .build());
            return "Workspace summary -> memories=" + memories.size()
                    + ", history=" + historySize + ", model=" + response.content();
        }
    }
}
