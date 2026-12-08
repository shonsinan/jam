package io.jam.capability.loader;

import io.jam.agent.AgentDefinition;
import io.jam.agent.AgentResponse;
import io.jam.agent.AgentSession;
import io.jam.capability.api.AgentControl;
import io.jam.capability.api.CapabilityAccessDeniedException;
import io.jam.capability.api.CapabilityManifest;
import io.jam.common.event.EventSubscriber;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.memory.MemoryRecord;
import io.jam.monitor.audit.AuditEvent;
import io.jam.monitor.audit.InMemoryAuditSink;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlGuardTest {

    private final InMemoryAuditSink sink = new InMemoryAuditSink();
    private final ControlGuard guard = new ControlGuard(sink);

    @Test
    void allowsDeclaredPermissionAndAudits() {
        AgentControl control = guard.guard(new StubControl(), manifest(
                "session:read", "tool:invoke:calculator"));

        control.session("s1");
        ToolResult result = control.invokeTool("calculator", Map.of("expression", "1+1"), "s1");

        assertTrue(result.success());
        List<AuditEvent> events = sink.getEvents();
        assertEquals(2, events.size());
        assertTrue(events.stream().allMatch(event -> event.decision() == AuditEvent.Decision.ALLOW));
        assertTrue(events.stream().anyMatch(event -> event.permission().equals("session:read")));
        assertTrue(events.stream().anyMatch(event -> event.permission().equals("tool:invoke:calculator")));
    }

    @Test
    void deniesUndeclaredPermissionAndAudits() {
        AgentControl control = guard.guard(new StubControl(), manifest("tool:invoke:calculator"));

        CapabilityAccessDeniedException error = assertThrows(CapabilityAccessDeniedException.class,
                () -> control.invokeTool("weather", Map.of("city", "北京"), "s1"));

        assertTrue(error.getMessage().contains("tool:invoke:weather"));
        AuditEvent event = sink.getEvents().get(0);
        assertEquals(AuditEvent.Decision.DENY, event.decision());
        assertEquals("tool:invoke:weather", event.permission());
        assertEquals("workspace-test", event.capabilityId());
    }

    @Test
    void deniesMissingMemoryPermission() {
        AgentControl control = guard.guard(new StubControl(), manifest("session:read"));

        assertThrows(CapabilityAccessDeniedException.class, () -> control.readMemory("s1", 10));
        assertEquals(AuditEvent.Decision.DENY, sink.getEvents().get(0).decision());
    }

    private CapabilityManifest manifest(String... permissions) {
        CapabilityManifest manifest = new CapabilityManifest();
        manifest.id = "workspace-test";
        manifest.entryClass = StubControl.class.getName();
        manifest.permissions = List.of(permissions);
        return manifest;
    }

    private static final class StubControl implements AgentControl {

        @Override
        public AgentSession session(String sessionId) {
            return new AgentSession(sessionId);
        }

        @Override
        public List<MemoryRecord> readMemory(String sessionId, int limit) {
            return List.of();
        }

        @Override
        public void writeMemory(MemoryRecord record) {
        }

        @Override
        public ChatResponse callModel(String sessionId, ChatRequest request) {
            return ChatResponse.text("ok");
        }

        @Override
        public ToolResult invokeTool(String toolName, Map<String, Object> arguments, String sessionId) {
            return ToolResult.ok("called " + toolName);
        }

        @Override
        public AutoCloseable subscribe(String topic, EventSubscriber subscriber) {
            return () -> {
            };
        }

        @Override
        public AgentResponse runSubAgent(AgentDefinition definition, String input) {
            return new AgentResponse("sub", input, List.of(), 0, "stop");
        }

        @Override
        public void registerHook(String topic, EventSubscriber subscriber) {
        }
    }
}
