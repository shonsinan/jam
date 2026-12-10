package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.tool.DefaultToolInvoker;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mock scenario with two real HTTP MCP servers exposing the same tool name (get_summary):
 * verifies qualified-name routing — bare name rejected with candidates, qualified names routed
 * to the right server, servers always receive the bare name.
 */
class McpMultiServerConflictTest {

    @Test
    void sameToolNameOnTwoServersRoutesByQualifiedName() throws Exception {
        try (StubMcpServer asset = new StubMcpServer("asset", """
                [{"name":"get_summary","description":"asset overview",
                  "inputSchema":{"type":"object","properties":{}},"annotations":{"readOnlyHint":true}},
                 {"name":"list_stations","description":"list stations",
                  "inputSchema":{"type":"object","properties":{}},"annotations":{"readOnlyHint":true}}]""");
                StubMcpServer inspect = new StubMcpServer("inspect", """
                [{"name":"get_summary","description":"inspection overview",
                  "inputSchema":{"type":"object","properties":{}},"annotations":{"readOnlyHint":true}},
                 {"name":"open_ticket","description":"open ticket",
                  "inputSchema":{"type":"object","properties":{}},"annotations":{"readOnlyHint":false}}]""")) {
            asset.start();
            inspect.start();

            DefaultToolInvoker invoker = new DefaultToolInvoker();
            invoker.setToolProviders(List.of(
                    new McpToolProvider("asset", asset.url(), ""),
                    new McpToolProvider("inspect", inspect.url(), "")));

            List<String> exposed = invoker.describe().stream().map(ToolDescriptor::name).toList();
            assertTrue(exposed.contains("asset.get_summary"));
            assertTrue(exposed.contains("inspect.get_summary"));
            assertTrue(exposed.contains("list_stations"), "unique names stay bare");
            assertTrue(exposed.contains("open_ticket"), "unique names stay bare");
            assertFalse(exposed.contains("get_summary"),
                    "the conflicting bare name must not be callable");

            ToolResult bare = invoker.invoke("get_summary", Map.of(), ToolContext.of("s1"));
            assertFalse(bare.success());
            assertTrue(bare.error().contains("多个服务"));
            assertTrue(bare.suggestion().contains("asset.get_summary"));
            assertTrue(bare.suggestion().contains("inspect.get_summary"));

            ToolResult assetResult = invoker.invoke("asset.get_summary", Map.of(), ToolContext.of("s1"));
            assertTrue(assetResult.success(), assetResult.error());
            assertTrue(assetResult.content().contains("from asset"));

            ToolResult inspectResult = invoker.invoke("inspect.get_summary", Map.of(), ToolContext.of("s1"));
            assertTrue(inspectResult.success(), inspectResult.error());
            assertTrue(inspectResult.content().contains("from inspect"));

            // Servers always receive the bare registered name, never the qualified alias.
            assertEquals(List.of("get_summary"), asset.calledNames());
            assertEquals(List.of("get_summary"), inspect.calledNames());

            // A unique bare name routes directly; write-level permission metadata survives.
            ToolResult writeDenied = invoker.invoke("open_ticket", Map.of(), ToolContext.of("s1"));
            assertFalse(writeDenied.success(), "open_ticket is write-level, default read ceiling blocks it");
            ToolResult writeAllowed = invoker.invoke("open_ticket", Map.of(),
                    ToolContext.of("s1", ToolPermission.WRITE));
            assertTrue(writeAllowed.success(), writeAllowed.error());
            assertEquals(List.of("get_summary", "open_ticket"), inspect.calledNames());
        }
    }

    /** Minimal MCP server stub: discover + tools/list (fixed payload) + tools/call (records name). */
    private static final class StubMcpServer implements AutoCloseable {

        private final HttpServer server;
        private final String tag;
        private final JsonNode tools;
        private final ObjectMapper mapper = new ObjectMapper();
        private final List<String> calledNames = new CopyOnWriteArrayList<>();

        StubMcpServer(String tag, String toolsJson) throws IOException {
            this.tag = tag;
            this.tools = mapper.readTree(toolsJson);
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.createContext("/mcp", this::handle);
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
        }

        List<String> calledNames() {
            return calledNames;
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
                case "server/discover" -> readTree("""
                        {"protocolVersions":["2026-07-28"],
                         "serverInfo":{"name":"%s","version":"1.0"},
                         "capabilities":{"tools":{"listChanged":false}}}""".formatted(tag));
                case "tools/list" -> {
                    ObjectNode payload = mapper.createObjectNode();
                    payload.set("tools", tools);
                    payload.put("ttlMs", 30000);
                    payload.put("cacheScope", "public");
                    yield payload;
                }
                case "tools/call" -> {
                    String name = request.path("params").path("name").asText();
                    calledNames.add(name);
                    yield readTree("{\"content\":[{\"type\":\"text\",\"text\":\"from " + tag
                            + ":" + name + "\"}],\"isError\":false}");
                }
                default -> null;
            };
            ObjectNode response = mapper.createObjectNode();
            response.put("jsonrpc", "2.0");
            response.set("id", request.path("id"));
            if (result != null) {
                response.set("result", result);
            } else {
                ObjectNode error = response.putObject("error");
                error.put("code", -32601);
                error.put("message", "Method not found");
            }
            byte[] bytes = mapper.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        private JsonNode readTree(String json) {
            try {
                return mapper.readTree(json);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
