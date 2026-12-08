package io.jam.bootstrap;

import io.jam.agent.AgentRequest;
import io.jam.agent.AgentResponse;
import io.jam.agent.AgentSession;
import io.jam.agent.DefaultAgentRuntime;
import io.jam.bootstrap.component.ComponentInfo;
import io.jam.bootstrap.component.ComponentInventory;
import io.jam.bootstrap.component.RecordingAuditSink;
import io.jam.bootstrap.control.CapabilityHost;
import io.jam.bootstrap.control.DefaultAgentControl;
import io.jam.bootstrap.lifecycle.LifecycleManager;
import io.jam.bootstrap.tool.ToolRegistry;
import io.jam.bootstrap.ui.UiFeatureCatalog;
import io.jam.capability.loader.CapabilityLoader;
import io.jam.capability.loader.LoadedCapability;
import io.jam.common.event.EventBus;
import io.jam.config.JamConfig;
import io.jam.llm.ChatModel;
import io.jam.memory.MemoryStore;
import io.jam.monitor.audit.AuditEvent;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolInvoker;
import io.jam.ui.InteractionHandler;
import io.jam.ui.UiFeature;
import io.jam.ui.UiProvider;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A running Jam application: assembled agent runtime plus capability host. Closing the application
 * unloads capabilities and releases every kernel resource.
 */
public class JamApplication implements AutoCloseable {

    private final JamConfig config;
    private final DefaultAgentRuntime runtime;
    private final ChatModel chatModel;
    private final MemoryStore memoryStore;
    private final ToolInvoker toolInvoker;
    private final ToolRegistry toolRegistry;
    private final EventBus eventBus;
    private final CapabilityLoader capabilityLoader;
    private final CapabilityHost capabilityHost;
    private final DefaultAgentControl control;
    private final LifecycleManager lifecycle;
    private final Map<String, AgentSession> sessions;
    private final ComponentInventory inventory;
    private final RecordingAuditSink auditSink;
    private final UiFeatureCatalog featureCatalog;
    private volatile UiProvider ui;
    private volatile InteractionHandler interactionHandler;
    private volatile boolean closed;

    public JamApplication(JamConfig config, DefaultAgentRuntime runtime, ChatModel chatModel,
                          MemoryStore memoryStore, ToolInvoker toolInvoker, ToolRegistry toolRegistry,
                          EventBus eventBus, CapabilityLoader capabilityLoader, CapabilityHost capabilityHost,
                          DefaultAgentControl control, LifecycleManager lifecycle,
                          Map<String, AgentSession> sessions, ComponentInventory inventory,
                          RecordingAuditSink auditSink, UiFeatureCatalog featureCatalog) {
        this.config = config;
        this.runtime = runtime;
        this.chatModel = chatModel;
        this.memoryStore = memoryStore;
        this.toolInvoker = toolInvoker;
        this.toolRegistry = toolRegistry;
        this.eventBus = eventBus;
        this.capabilityLoader = capabilityLoader;
        this.capabilityHost = capabilityHost;
        this.control = control;
        this.lifecycle = lifecycle;
        this.sessions = sessions;
        this.inventory = inventory;
        this.auditSink = auditSink;
        this.featureCatalog = featureCatalog;
    }

    public AgentResponse chat(String input) {
        return chat("default", input);
    }

    public AgentResponse chat(String sessionId, String input) {
        return chat(sessionId, input, List.of());
    }

    /**
     * Chat with the UI features the user activated for this turn. Activation-gated tools stay hidden
     * from the model otherwise.
     */
    public AgentResponse chat(String sessionId, String input, List<String> activeFeatures) {
        return chat(sessionId, input, activeFeatures, "");
    }

    /**
     * Chat with per-user memory isolation. When {@code userId} is non-blank, semantic facts and
     * episodes are scoped to {@code "user-<userId>"} so that each user has an independent long-term
     * memory. Session history is already isolated by sessionId.
     */
    public AgentResponse chat(String sessionId, String input, List<String> activeFeatures,
            String userId) {
        ensureOpen();
        List<ToolDescriptor> registered = toolInvoker.describe();
        Set<String> allowedTools = featureCatalog.allowedTools(
                activeFeatures, registered.stream().map(ToolDescriptor::name).toList());
        AgentRequest request = AgentRequest.of(input)
                .withAllowedTools(allowedTools)
                .withUserId(userId)
                .withInteractionHandler(interactionHandler);
        return runtime.chat(session(sessionId), request);
    }

    public List<UiFeature> features() {
        return featureCatalog.features();
    }

    public AgentSession session(String sessionId) {
        String id = sessionId == null || sessionId.isBlank() ? "default" : sessionId;
        return sessions.computeIfAbsent(id, AgentSession::new);
    }

    public Object invokeCapabilityAction(String capabilityId, String actionName, Map<String, Object> arguments) {
        ensureOpen();
        return capabilityHost.invokeAction(capabilityId, actionName, arguments);
    }

    public List<LoadedCapability> capabilities() {
        return capabilityLoader.getRegistry().list();
    }

    public List<ComponentInfo> components() {
        return inventory.components();
    }

    public ComponentInventory inventory() {
        return inventory;
    }

    public List<AuditEvent> recentAudit(int limit) {
        return auditSink.recent(limit);
    }

    public UiProvider ui() {
        return ui;
    }

    public void attachUi(UiProvider provider) {
        this.ui = provider;
    }

    public void setInteractionHandler(InteractionHandler handler) {
        this.interactionHandler = handler;
    }

    public Map<String, AgentSession> sessions() {
        return sessions;
    }

    public JamConfig getConfig() {
        return config;
    }

    public DefaultAgentRuntime getRuntime() {
        return runtime;
    }

    public ChatModel getChatModel() {
        return chatModel;
    }

    public MemoryStore getMemoryStore() {
        return memoryStore;
    }

    public ToolInvoker getToolInvoker() {
        return toolInvoker;
    }

    public EventBus getEventBus() {
        return eventBus;
    }

    public CapabilityLoader getCapabilityLoader() {
        return capabilityLoader;
    }

    public CapabilityHost getCapabilityHost() {
        return capabilityHost;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("JamApplication is already closed");
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (ui != null) {
            ui.stop();
            ui = null;
        }
        for (LoadedCapability loaded : capabilityLoader.getRegistry().list()) {
            capabilityLoader.unload(loaded.manifest().id);
        }
        capabilityHost.refresh();
        control.destroy();
        runtime.destroy();
        eventBus.destroy();
        lifecycle.close();
    }
}
