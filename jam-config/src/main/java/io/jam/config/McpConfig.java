package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/** MCP host configuration: the list of remote servers this application consumes. */
public class McpConfig {

    /** Remote MCP servers. Empty means none configured in YAML; the legacy
     * {@code jam.mcp.endpoint} system property maps to a single "default" entry at assembly time. */
    public List<McpServerConfig> servers = new ArrayList<>();
}
