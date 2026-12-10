package io.jam.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.config.JamConfig;
import io.jam.config.McpServerConfig;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Full assembly smoke: two MCP servers declared in config with a colliding tool name route
 * through the application invoker by qualified name.
 */
class McpMultiServerAssemblyTest {

    @Test
    void twoConfiguredServersWithNameCollisionRouteByQualifiedName() throws Exception {
        try (StubServer asset = new StubServer("asset");
                StubServer inspect = new StubServer("inspect")) {
            asset.start();
            inspect.start();

            JamConfig config = new JamConfig();
            config.ui.type = "none";
            config.agent.defaultAgent.tools = List.of(); // no allow-list restriction
            McpServerConfig assetEntry = new McpServerConfig();
            assetEntry.id = "asset";
            assetEntry.endpoint = asset.url();
            McpServerConfig inspectEntry = new McpServerConfig();
            inspectEntry.id = "inspect";
            inspectEntry.endpoint = inspect.url();
            config.mcp.servers = List.of(assetEntry, inspectEntry);

            try (JamApplication app = JamBootstrap.start(config)) {
                ToolResult bare = app.getToolInvoker().invoke("get_summary", Map.of(),
                        ToolContext.of("s1"));
                assertFalse(bare.success());
                assertTrue(bare.suggestion().contains("asset.get_summary"));
                assertTrue(bare.suggestion().contains("inspect.get_summary"));

                ToolResult qualified = app.getToolInvoker().invoke("inspect.get_summary", Map.of(),
                        ToolContext.of("s1"));
                assertTrue(qualified.success(), qualified.error());
                assertTrue(qualified.content().contains("from inspect"));
            }
        }
    }

    /** Minimal MCP server exposing one read tool named get_summary. */
    private static final class StubServer implements AutoCloseable {

        private final HttpServer server;
        private final String tag;
        private final ObjectMapper mapper = new ObjectMapper();

        StubServer(String tag) throws IOException {
            this.tag = tag;
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.createContext("/mcp", this::handle);
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
        }

        void start() {
            server.start();
        }

        @Override
        public void close() {
            server.stop(0);
        }

        private void handle(HttpExchange exchange) throws IOException {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonNode request = mapper.readTree(body);
            String method = request.path("method").asText();
            JsonNode result = switch (method) {
                case "server/discover" -> mapper.readTree("""
                        {"protocolVersions":["2026-07-28"],
                         "serverInfo":{"name":"%s","version":"1.0"},
                         "capabilities":{"tools":{}}}""".formatted(tag));
                case "tools/list" -> mapper.readTree("""
                        {"tools":[{"name":"get_summary","description":"%s overview",
                          "inputSchema":{"type":"object","properties":{}},
                          "annotations":{"readOnlyHint":true}}]}""".formatted(tag));
                case "tools/call" -> mapper.readTree(
                        "{\"content\":[{\"type\":\"text\",\"text\":\"from " + tag
                                + "\"}],\"isError\":false}");
                default -> null;
            };
            ObjectNode response = mapper.createObjectNode();
            response.put("jsonrpc", "2.0");
            response.set("id", request.path("id"));
            if (result != null) {
                response.set("result", result);
            } else {
                response.putObject("error").put("code", -32601).put("message", "Method not found");
            }
            byte[] bytes = mapper.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }
    }
}
