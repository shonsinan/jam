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
}
