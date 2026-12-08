package io.jam.ui;

import java.util.List;

/**
 * A user-facing feature rendered by a UI. Features are declared in configuration and bind UI
 * presentation (label, icon, tooltip, placement) to the tools they unlock.
 *
 * <p>When {@code requiresActivation} is true the bound tools stay hidden from the model until the
 * user activates the feature for a chat turn. This allows opt-in capabilities such as web search.
 */
public record UiFeature(
        String id,
        String label,
        String icon,
        String tooltip,
        String placement,
        List<String> tools,
        boolean defaultActive,
        boolean requiresActivation,
        int order) {

    public UiFeature {
        tools = tools == null ? List.of() : List.copyOf(tools);
    }
}
