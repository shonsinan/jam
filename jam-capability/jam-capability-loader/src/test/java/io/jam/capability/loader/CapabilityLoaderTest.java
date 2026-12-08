package io.jam.capability.loader;

import io.jam.agent.AgentDefinition;
import io.jam.agent.AgentResponse;
import io.jam.agent.AgentSession;
import io.jam.capability.api.AgentCapability;
import io.jam.capability.api.AgentControl;
import io.jam.capability.api.CapabilityContext;
import io.jam.capability.api.CapabilityManifest;
import io.jam.common.event.DefaultEventBus;
import io.jam.common.event.EventSubscriber;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.memory.MemoryRecord;
import io.jam.monitor.audit.InMemoryAuditSink;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CapabilityLoaderTest {

    private final InMemoryAuditSink sink = new InMemoryAuditSink();

    @Test
    void strictModeRejectsAllWhenWhitelistEmpty() {
        CapabilityLoader loader = loader("STRICT", List.of());

        LoadedCapability loaded = loader.load(manifest());

        assertNull(loaded);
        assertEquals(0, loader.getRegistry().list().size());
    }

    @Test
    void whitelistRejectsCapabilityNotListed() {
        CapabilityLoader loader = loader("PERMISSIVE", List.of("other"));

        assertNull(loader.load(manifest()));
        assertEquals(0, loader.getRegistry().list().size());
    }

    @Test
    void loadsWhitelistedCapabilityAndUnloadsIt() {
        CapabilityLoader loader = loader("PERMISSIVE", List.of("test-capability"));
        TestCapability.destroyed = 0;

        LoadedCapability loaded = loader.load(manifest());

        assertNotNull(loaded);
        assertEquals(CapabilityState.LOADED, loaded.state());
        assertEquals("test-capability", TestCapability.initializedId);
        assertEquals(1, loader.getRegistry().list().size());

        loader.unload("test-capability");

        assertEquals(0, loader.getRegistry().list().size());
        assertEquals(1, TestCapability.destroyed);
    }

    private CapabilityLoader loader(String mode, List<String> whitelist) {
        return new CapabilityLoader(new WhitelistPolicy(mode, whitelist), sink, new DefaultEventBus(),
                new StubControl(), TestCapability.class.getClassLoader());
    }

    private CapabilityManifest manifest() {
        CapabilityManifest manifest = new CapabilityManifest();
        manifest.id = "test-capability";
        manifest.entryClass = TestCapability.class.getName();
        manifest.permissions = List.of("session:read");
        return manifest;
    }

    public static final class TestCapability implements AgentCapability {

        static String initializedId;
        static int destroyed;

        @Override
        public String id() {
            return "test-capability";
        }

        @Override
        public void initialize(CapabilityContext context) {
            initializedId = context.manifest().id;
        }

        @Override
        public void destroy() {
            destroyed++;
        }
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
