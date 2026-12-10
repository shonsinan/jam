package io.jam.bootstrap.ui;

import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.component.ComponentInfo;
import io.jam.capability.loader.LoadedCapability;
import io.jam.monitor.audit.AuditEvent;
import io.jam.ui.UiAudit;
import io.jam.ui.UiCapability;
import io.jam.ui.UiChatResult;
import io.jam.ui.UiComponentInfo;
import io.jam.ui.UiContext;
import io.jam.ui.UiFeature;
import io.jam.ui.InteractionHandler;

import java.util.List;
import java.util.Map;

/**
 * Adapts a running {@link JamApplication} to the narrow {@link UiContext} contract so UI modules
 * never depend on bootstrap internals.
 */
public class JamUiContext implements UiContext {

    private final JamApplication application;

    public JamUiContext(JamApplication application) {
        this.application = application;
    }

    @Override
    public String applicationName() {
        return application.getConfig().application.name;
    }

    @Override
    public List<UiComponentInfo> components() {
        return application.components().stream()
                .map(this::toComponent)
                .toList();
    }

    @Override
    public List<UiCapability> capabilities() {
        return application.capabilities().stream()
                .map(LoadedCapability::manifest)
                .map(manifest -> new UiCapability(manifest.id, manifest.name, manifest.version,
                        manifest.permissions, manifest.actions, manifest.hooks))
                .toList();
    }

    @Override
    public List<UiFeature> features() {
        return application.features();
    }

    @Override
    public UiChatResult chat(String sessionId, String input) {
        return chat(sessionId, input, List.of());
    }

    @Override
    public UiChatResult chat(String sessionId, String input, List<String> activeFeatures) {
        return chat(sessionId, input, activeFeatures, "");
    }

    @Override
    public UiChatResult chat(String sessionId, String input, List<String> activeFeatures,
            String userId) {
        return chat(sessionId, input, activeFeatures, userId, null);
    }

    @Override
    public UiChatResult chat(String sessionId, String input, List<String> activeFeatures,
            String userId, InteractionHandler handler) {
        if (handler != null) {
            application.setInteractionHandler(handler);
        }
        AgentResponse response = application.chat(sessionId, input, activeFeatures, userId);
        return new UiChatResult(response.sessionId(), response.content(), response.steps(),
                response.finishReason());
    }

    @Override
    public Object invokeAction(String capabilityId, String action, Map<String, Object> arguments) {
        return application.invokeCapabilityAction(capabilityId, action, arguments);
    }

    @Override
    public List<UiAudit> recentAudit(int limit) {
        return application.recentAudit(limit).stream()
                .map(this::toAudit)
                .toList();
    }

    @Override
    public String importKnowledgeDocument(String path) {
        return application.importKnowledgeDocument(path);
    }

    @Override
    public List<String> knowledgeSupportedExtensions() {
        return application.knowledgeSupportedExtensions();
    }

    @Override
    public int knowledgeChunkCount() {
        return application.knowledgeChunkCount();
    }

    private UiComponentInfo toComponent(ComponentInfo info) {
        return new UiComponentInfo(info.id(), info.name(), info.layer(), info.type(),
                info.implementation(), info.required(), info.status(), info.features());
    }

    private UiAudit toAudit(AuditEvent event) {
        return new UiAudit(event.decision().name(), event.capabilityId(), event.action(),
                event.permission(), event.target(), event.timestamp(), event.error());
    }
}
