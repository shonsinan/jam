package io.jam.agent;

import io.jam.tool.ToolPermission;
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
 *
 * <p>{@code toolPermission} is an optional per-request override of the session tool permission
 * ceiling. When {@code null} the agent definition's default (read-only unless configured) applies.
 */
public record AgentRequest(String input, Map<String, Object> attributes, Set<String> allowedTools,
        String userId, InteractionHandler interactionHandler, ToolPermission toolPermission) {

    public AgentRequest {
        attributes = attributes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        allowedTools = allowedTools == null
                ? null
                : Collections.unmodifiableSet(new LinkedHashSet<>(allowedTools));
        userId = userId == null ? "" : userId.trim();
    }

    /** Backwards-compatible request without a permission override. */
    public AgentRequest(String input, Map<String, Object> attributes, Set<String> allowedTools,
            String userId, InteractionHandler interactionHandler) {
        this(input, attributes, allowedTools, userId, interactionHandler, null);
    }

    public static AgentRequest of(String input) {
        return new AgentRequest(input, Collections.emptyMap(), null, "", null, null);
    }

    public AgentRequest withAllowedTools(Set<String> tools) {
        return new AgentRequest(input, attributes, tools, userId, interactionHandler, toolPermission);
    }

    public AgentRequest withUserId(String userId) {
        return new AgentRequest(input, attributes, allowedTools, userId, interactionHandler, toolPermission);
    }

    public AgentRequest withInteractionHandler(InteractionHandler handler) {
        return new AgentRequest(input, attributes, allowedTools, userId, handler, toolPermission);
    }

    public AgentRequest withToolPermission(ToolPermission permission) {
        return new AgentRequest(input, attributes, allowedTools, userId, interactionHandler, permission);
    }
}
