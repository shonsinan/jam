package io.jam.tool.mcp;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Exposes tools of a remote MCP server as local tools. Disabled when no endpoint is configured.
 */
public class McpToolProvider implements ToolProvider {

    private final String endpoint;
    private final String apiKey;
    private volatile List<Tool> tools;

    public McpToolProvider() {
        String configured = System.getProperty("jam.mcp.endpoint");
        if (configured == null || configured.isEmpty()) {
            configured = System.getenv("JAM_MCP_ENDPOINT");
        }
        this.endpoint = configured == null ? "" : configured;
        String key = System.getProperty("jam.mcp.api-key");
        if (key == null || key.isEmpty()) {
            key = System.getenv("JAM_MCP_API_KEY");
        }
        this.apiKey = key == null ? "" : key;
    }

    @Override
    public String name() {
        return "mcp";
    }

    @Override
    public List<Tool> tools() {
        if (endpoint.isEmpty()) {
            return List.of();
        }
        List<Tool> current = tools;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (tools == null) {
                List<Tool> loaded = new ArrayList<>();
                McpClient client = new McpClient(endpoint, apiKey);
                client.initialize();
                for (ToolDescriptor descriptor : client.listTools()) {
                    loaded.add(new McpTool(client, descriptor));
                }
                tools = List.copyOf(loaded);
            }
            return tools;
        }
    }

    private static final class McpTool implements Tool {

        private final McpClient client;
        private final ToolDescriptor descriptor;

        private McpTool(McpClient client, ToolDescriptor descriptor) {
            this.client = client;
            this.descriptor = descriptor;
        }

        @Override
        public ToolDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            return client.callTool(call.name(), call.arguments());
        }
    }
}
