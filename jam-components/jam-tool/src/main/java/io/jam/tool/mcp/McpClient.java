package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import io.jam.common.url.JamURL;
import io.jam.protocol.RpcException;
import io.jam.protocol.transport.Client;
import io.jam.protocol.transport.HttpTransport;
import io.jam.protocol.transport.Request;
import io.jam.protocol.transport.Response;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal MCP client over HTTP JSON-RPC (initialize / tools/list / tools/call).
 */
public class McpClient {

    private final String endpoint;
    private final String apiKey;
    private final HttpTransport transport = new HttpTransport();
    private final JsonRpc jsonRpc = new JsonRpc();
    private final AtomicInteger ids = new AtomicInteger();

    public McpClient(String endpoint, String apiKey) {
        this.endpoint = endpoint;
        this.apiKey = apiKey == null ? "" : apiKey;
    }

    public JsonNode initialize() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", "2024-11-05");
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", "jam", "version", "0.1.0"));
        return call("initialize", params);
    }

    public List<ToolDescriptor> listTools() {
        JsonNode result = call("tools/list", Map.of());
        List<ToolDescriptor> tools = new ArrayList<>();
        for (JsonNode tool : result.path("tools")) {
            tools.add(ToolDescriptor.of(
                    tool.path("name").asText(),
                    tool.path("description").asText(""),
                    tool.path("inputSchema").toString()));
        }
        return tools;
    }

    public ToolResult callTool(String name, Map<String, Object> arguments) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", name);
        params.put("arguments", arguments);
        JsonNode result = call("tools/call", params);
        StringBuilder content = new StringBuilder();
        for (JsonNode item : result.path("content")) {
            if (item.hasNonNull("text")) {
                content.append(item.get("text").asText());
            }
        }
        if (result.path("isError").asBoolean(false)) {
            return ToolResult.error(content.toString());
        }
        return ToolResult.ok(content.toString());
    }

    private JsonNode call(String method, Map<String, Object> params) {
        String body = jsonRpc.request(ids.incrementAndGet(), method, params);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json");
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        try (Client client = transport.connect(JamURL.valueOf(endpoint))) {
            Response response = client.execute(Request.post(endpoint, headers, body));
            if (!response.isSuccess()) {
                throw new RpcException("MCP request failed with status " + response.status());
            }
            JsonNode root = jsonRpc.parse(response.body());
            if (root.has("error")) {
                throw new RpcException("MCP error: " + root.get("error"));
            }
            return root.path("result");
        }
    }
}
