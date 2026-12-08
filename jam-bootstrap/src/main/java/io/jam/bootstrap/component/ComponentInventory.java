package io.jam.bootstrap.component;

import io.jam.registry.ComponentDescriptor;
import io.jam.registry.ComponentRegistry;
import io.jam.registry.DefaultComponentRegistry;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Records every component wired at startup, exposes them for introspection and verifies that the
 * required core components are present before the application starts.
 */
public class ComponentInventory {

    private final ComponentRegistry registry = new DefaultComponentRegistry();
    private final List<ComponentInfo> components = new CopyOnWriteArrayList<>();

    public void register(ComponentInfo info, Object component) {
        if (info == null) {
            return;
        }
        components.add(info);
        if (component != null) {
            registry.register(new ComponentDescriptor(info.id(), info.type(), info.implementation(),
                    java.util.Map.of("layer", info.layer(), "status", info.status(),
                            "required", String.valueOf(info.required()))), component);
        }
    }

    public void register(ComponentInfo info) {
        register(info, null);
    }

    public List<ComponentInfo> components() {
        return List.copyOf(components);
    }

    public ComponentRegistry registry() {
        return registry;
    }

    public ComponentInfo find(String id) {
        for (ComponentInfo info : components) {
            if (info.id().equals(id)) {
                return info;
            }
        }
        return null;
    }

    /**
     * Fails fast when a required core component is missing. The kernel cannot run without a model
     * connection and the input/output pipeline.
     */
    public void verifyRequired() {
        List<String> missing = components.stream()
                .filter(info -> info.required() && !"active".equals(info.status()))
                .map(ComponentInfo::id)
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Required core components are not active: " + missing);
        }
        List<String> requiredIds = List.of("event-bus", "llm.provider", "llm.chat-model",
                "memory.store", "memory.context", "tool.invoker", "agent.runtime", "agent.control");
        List<String> absent = requiredIds.stream()
                .filter(id -> components.stream().noneMatch(info -> info.id().equals(id)
                        && "active".equals(info.status())))
                .toList();
        if (!absent.isEmpty()) {
            throw new IllegalStateException("Required core components are missing: " + absent);
        }
    }
}
