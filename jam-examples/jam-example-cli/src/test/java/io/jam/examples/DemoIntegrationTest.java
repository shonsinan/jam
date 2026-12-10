package io.jam.examples;

import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.JamBootstrap;
import io.jam.common.extension.ExtensionLoader;
import io.jam.config.ConfigLoader;
import io.jam.config.JamConfig;
import io.jam.config.UiFeatureConfig;
import io.jam.monitor.audit.AuditEvent;
import io.jam.monitor.audit.AuditSink;
import io.jam.monitor.audit.InMemoryAuditSink;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoIntegrationTest {

    @Test
    void runsToolLoopAndAuditsCapabilityCalls() {
        JamConfig config = testConfig();
        config.capability.mode = "PERMISSIVE";
        config.capability.whitelist = List.of("workspace");
        config.capability.audit.sink = "memory";

        InMemoryAuditSink sink = (InMemoryAuditSink) ExtensionLoader
                .getExtensionLoader(AuditSink.class).getExtension("memory");
        sink.clear();

        try (JamApplication application = JamBootstrap.start(config)) {
            assertEquals(1, application.capabilities().size());
            assertEquals("workspace", application.capabilities().get(0).manifest().id);
            assertTrue(application.components().stream()
                            .anyMatch(component -> "llm.chat-model".equals(component.id())
                                    && component.required()),
                    "chat model must be a required core component");
            assertTrue(application.components().stream()
                            .anyMatch(component -> "logic.engine".equals(component.id())
                                    && "active".equals(component.status())),
                    "logic engine should be enabled by default");

            AgentResponse response = application.chat("default", "帮我算 12*8");
            assertTrue(response.content().contains("96"),
                    "expected calculator result, got: " + response.content());

            Object summary = application.invokeCapabilityAction("workspace", "summarizeWorkspace",
                    Map.of("sessionId", "default"));
            assertTrue(String.valueOf(summary).contains("Workspace summary"));
        }

        assertTrue(sink.getEvents().stream()
                        .anyMatch(event -> "workspace".equals(event.capabilityId())
                                && event.decision() == AuditEvent.Decision.ALLOW),
                "expected ALLOW audit records for the workspace capability");
    }

    @Test
    void featureActivationGatesBoundTools() {
        JamConfig config = testConfig();
        UiFeatureConfig calculator = new UiFeatureConfig();
        calculator.id = "calculator";
        calculator.label = "计算器";
        calculator.tools = List.of("calculator");
        config.ui.features.add(calculator);

        try (JamApplication application = JamBootstrap.start(config)) {
            AgentResponse hidden = application.chat("default", "帮我算 12*8");
            assertFalse(hidden.content().contains("工具[calculator]"),
                    "calculator must stay hidden until activated, got: " + hidden.content());

            AgentResponse activated = application.chat("default", "帮我算 12*8", List.of("calculator"));
            assertTrue(activated.content().contains("工具[calculator]返回：96"),
                    "expected calculator tool output after activation, got: " + activated.content());
        }
    }

    @Test
    void strictModeRejectsCapabilitiesWithoutWhitelist() {
        JamConfig config = testConfig();
        config.capability.mode = "STRICT";
        config.capability.whitelist = List.of();

        try (JamApplication application = JamBootstrap.start(config)) {
            assertTrue(application.capabilities().isEmpty());
        }
    }

    @Test
    void startsHtmlUiAutomaticallyWhenConfigured() {
        JamConfig config = testConfig();
        config.ui.type = "html";
        config.ui.port = 0;

        try (JamApplication application = JamBootstrap.start(config)) {
            assertTrue(application.ui() != null, "configured UI should auto-start");
            assertEquals("html", application.ui().name());
            assertTrue(application.components().stream()
                    .anyMatch(component -> "ui.html".equals(component.id())));
        }
    }

    /** Deterministic offline config; production application.yaml keeps its real model settings. */
    private static JamConfig testConfig() {
        JamConfig config = ConfigLoader.loadFromClasspath("application.yaml");
        var agent = config.agent.defaultAgent;
        agent.model.provider = "mock";
        agent.model.name = "mock-echo";
        agent.model.baseUrl = "";
        agent.model.apiKey = "";
        agent.models.clear();
        agent.routing.mode = "fixed";
        config.ui.type = "none";
        return config;
    }
}
