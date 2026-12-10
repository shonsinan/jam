package io.jam.tool.skill.md;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * One parsed SKILL.md: the YAML frontmatter identification fields plus the Markdown body.
 * The body stays on disk until the model loads it; only name and description form the
 * always-resident announcement segment.
 */
public record SkillMd(String name, String description, String license, String compatibility,
        Map<String, String> metadata, List<String> allowedTools, String body, int bodyLineCount,
        Path directory) {

    public SkillMd {
        license = license == null ? "" : license;
        compatibility = compatibility == null ? "" : compatibility;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        allowedTools = allowedTools == null ? List.of() : List.copyOf(allowedTools);
        body = body == null ? "" : body;
    }
}
