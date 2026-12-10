package io.jam.tool.skill;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * YAML skill manifest loaded from the classpath {@code skills/} directory.
 */
public class SkillManifest {

    public String name;
    public String description = "";
    public Map<String, Object> parameters = new LinkedHashMap<>();
    public String responseTemplate = "";
    /** Side-effect permission ceiling: read (default), write or irreversible. */
    public String permission = "read";
    /** Required for non-read skills so retries can be safely deduplicated. */
    public boolean idempotent = false;
}
