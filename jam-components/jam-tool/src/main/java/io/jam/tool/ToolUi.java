package io.jam.tool;

/**
 * UI presentation declared by a tool. The UI discovers these declarations from the loaded tools and
 * renders the feature without any central configuration.
 *
 * <p>When {@code requiresActivation} is true the tool is hidden from the model until the user
 * activates the feature for the current turn; this is the "trigger" mode used by e.g. web search.
 *
 * <p>When {@code requiresApproval} is true the agent runtime will ask the user to confirm each
 * invocation before executing the tool. This is used by potentially dangerous tools such as shell
 * execution.
 */
public record ToolUi(String label, String icon, String tooltip, String placement,
        boolean defaultActive, boolean requiresActivation, boolean requiresApproval, int order) {

    public ToolUi {
        label = label == null ? "" : label;
        icon = icon == null || icon.isBlank() ? "tool" : icon;
        tooltip = tooltip == null ? "" : tooltip;
        placement = placement == null || placement.isBlank() ? "composer" : placement;
    }

    /** Convenience constructor without requiresApproval (defaults to false). */
    public ToolUi(String label, String icon, String tooltip, String placement,
            boolean defaultActive, boolean requiresActivation, int order) {
        this(label, icon, tooltip, placement, defaultActive, requiresActivation, false, order);
    }

    /**
     * A trigger feature: hidden by default, the user must activate it before the tool becomes
     * callable for a turn.
     */
    public static ToolUi triggered(String label, String icon, String tooltip, int order) {
        return new ToolUi(label, icon, tooltip, "composer", false, true, false, order);
    }

    /**
     * An always-available feature the user may switch off; it is shown as active by default.
     */
    public static ToolUi onByDefault(String label, String icon, String tooltip, int order) {
        return new ToolUi(label, icon, tooltip, "composer", true, false, false, order);
    }

    /**
     * A trigger feature that also requires per-invocation user approval. Used by dangerous tools
     * such as shell execution.
     */
    public static ToolUi approvalRequired(String label, String icon, String tooltip, int order) {
        return new ToolUi(label, icon, tooltip, "composer", false, true, true, order);
    }
}
