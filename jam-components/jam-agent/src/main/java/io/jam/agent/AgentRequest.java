package io.jam.agent;

import io.jam.ui.InteractionHandler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * User request sent to an agent.
 *
 * <p>{@code allowedTools} is the per-turn tool restriction. {@code null} means no restriction;
 * an empty set means no tool may be used for this turn.
 *
 * <p>{@code userId} namespaces the memory scope so that semantic facts and episodes are isolated
 * per user. When blank the configured default scope is used.
 *
 * <p>{@code interactionHandler} allows the runtime to interact with the user mid-conversation
 * (confirmations, choices, free-form input). May be {@code null} when no UI is available.
 */
public record AgentRequest(String input, Map<String, Object> attributes, Set<String> allowedTools,
        String userId, InteractionHandler interactionHandler) {

    public AgentRequest {
        attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        allowedTools = allowedTools == null
                ? null
                : Collections.unmodifiableSet(new LinkedHashSet<>(allowedTools));
        userId = userId == null ? "" : userId.trim();
    }

    public static AgentRequest of(String input) {
        return new AgentRequest(input, Collections.emptyMap(), null, "", null);
    }

    public AgentRequest withAllowedTools(Set<String> tools) {
        return new AgentRequest(input, attributes, tools, userId, interactionHandler);
    }

    public AgentRequest withUserId(String userId) {
        return new AgentRequest(input, attributes, allowedTools, userId, interactionHandler);
    }

    public AgentRequest withInteractionHandler(InteractionHandler handler) {
        return new AgentRequest(input, attributes, allowedTools, userId, handler);
    }
}
