package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Optional override for a UI feature declared by a tool.
 *
 * <p>When {@link #id} matches the name of a registered tool that declares {@code ToolUi}, only the
 * non-blank strings and non-null booleans below replace the tool declaration. When no tool declares
 * UI metadata, this entry creates a standalone feature that gates the tools listed in
 * {@link #tools} (defaults to {@link #id}).
 */
public class UiFeatureConfig {

    /** Feature id, which is the tool name for tool-declared features. */
    public String id = "";
    public String label = "";
    public String icon = "";
    public String tooltip = "";
    public String placement = "";
    /** Tools gated by a standalone feature; defaults to {@link #id}. */
    public List<String> tools = new ArrayList<>();
    /** Null keeps the tool declaration (or {@code false} for standalone features). */
    public Boolean defaultActive;
    /** Null keeps the tool declaration (or {@code true} for standalone features). */
    public Boolean requiresActivation;
    /** Negative keeps the tool declaration (or defaults to 100 for standalone features). */
    public int order = -1;
}
