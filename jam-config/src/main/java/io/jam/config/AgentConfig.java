package io.jam.config;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent configuration block, maps {@code jam.agent.default.*}.
 */
public class AgentConfig {

    @JsonProperty("default")
    public AgentDefinitionConfig defaultAgent = new AgentDefinitionConfig();

    public Map<String, AgentDefinitionConfig> definitions = new LinkedHashMap<>();

    public AgentDefinitionConfig resolve(String name) {
        if (name == null || name.isEmpty() || "default".equals(name)) {
            return defaultAgent;
        }
        return definitions.getOrDefault(name, defaultAgent);
    }
}
