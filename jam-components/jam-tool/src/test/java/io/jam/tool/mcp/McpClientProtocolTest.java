package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Protocol-shape tests for the MCP client against a stub server speaking either the
 * self-describing dialect (server/discover + _meta) or the legacy initialize handshake.
 */
class McpClientProtocolTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void discoverFirstWithSelfDescribingRequestsAndRoutingHeaders() throws Exception {
        try (StubMcpServer server = new StubMcpServer(true)) {
            server.start();
            McpClient client = new McpClient(server.url(), "");

            client.connect();
            assertEquals("2026-07-28", client.protocolVersion());
            assertEquals("stub", client.serverInfo().path("name").asText());
            assertEquals("server/discover", server.requests.get(0).method(),
                    "new dialect must probe via server/discover first");

            List<ToolDescriptor> tools = client.listTools().tools();
            assertEquals(1, tools.size());
            assertEquals("demo_read", tools.get(0).name());
            assertEquals(ToolPermission.READ, tools.get(0).permission(),
                    "readOnlyHint must map to READ");

            ToolResult result = client.callTool("demo_read", Map.of("q", "x"));
            assertTrue(result.success());
            assertEquals("called", result.content());

            for (StubMcpServer.Recorded request : server.requests) {
                assertEquals("2026-07-28", request.header("MCP-Protocol-Version"));
                assertEquals(request.method(), request.header("Mcp-Method"),
                        "routing header must match the body method");
                assertTrue(request.body().contains("\"_meta\""),
                        "every request must carry identity in params._meta");
                assertTrue(request.body().contains("io.modelcontextprotocol/clientInfo"));
            }
            StubMcpServer.Recorded callRequest = server.requests.get(server.requests.size() - 1);
            assertEquals("tools/call", callRequest.method());
            assertEquals("demo_read", callRequest.header("Mcp-Name"),
                    "targeted requests must carry the Mcp-Name routing header");
        }
    }

    @Test
    void fallsBackToLegacyInitializeAndNegotiatesVersion() throws Exception {
        try (StubMcpServer server = new StubMcpServer(false)) {
            server.start();
            McpClient client = new McpClient(server.url(), "");

            client.connect();

            assertEquals("server/discover", server.requests.get(0).method());
            assertEquals("initialize", server.requests.get(1).method(),
                    "unknown server/discover must fall back to the legacy handshake");
            assertEquals("2025-11-25", client.protocolVersion(),
                    "legacy handshake negotiates the server-chosen version");

            JsonNode initBody = mapper.readTree(server.requests.get(1).body());
            JsonNode initParams = initBody.path("params");
            assertTrue(initParams.path("_meta").isMissingNode(),
                    "legacy handshake keeps identity as top-level params, no _meta");
            assertEquals("jam", initParams.path("clientInfo").path("name").asText());

            client.listTools();
            StubMcpServer.Recorded listRequest = server.requests.get(2);
            assertEquals("2025-11-25", listRequest.header("MCP-Protocol-Version"),
                    "subsequent requests must carry the negotiated version");
            assertTrue(listRequest.body().contains("\"_meta\""),
                    "even on legacy servers, follow-up requests stay self-describing");
        }
    }

    @Test
    void businessErrorMapsToToolResultNotProtocolError() throws Exception {
        try (StubMcpServer server = new StubMcpServer(true)) {
            server.failNextCall = true;
            server.start();
            McpClient client = new McpClient(server.url(), "");
            client.connect();

            ToolResult result = client.callTool("demo_read", Map.of());

            assertFalse(result.success(), "isError=true must surface as ToolResult.error");
            assertTrue(result.error().contains("boom"));
        }
    }

    /** Minimal stub MCP server recording every request and answering a fixed capability set. */
    private static final class StubMcpServer implements AutoCloseable {

        private final HttpServer server;
        private final boolean newDialect;
        private final List<Recorded> requests = new ArrayList<>();
        private final ObjectMapper mapper = new ObjectMapper();
        private volatile boolean failNextCall;

        StubMcpServer(boolean newDialect) throws IOException {
            this.newDialect = newDialect;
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
            TreeMap<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            headers.putAll(exchange.getRequestHeaders());
            requests.add(new Recorded(method, headers, body));

            JsonNode result = switch (method) {
                case "server/discover" -> newDialect
                        ? readTree("""
                        {"protocolVersions":["2025-11-25","2026-07-28"],
                         "serverInfo":{"name":"stub","version":"1.0"},
                         "capabilities":{"tools":{"listChanged":false}}}""")
                        : null;
                case "initialize" -> readTree("""
                        {"protocolVersion":"2025-11-25",
                         "serverInfo":{"name":"stub-old","version":"0.9"},
                         "capabilities":{"tools":{}}}""");
                case "tools/list" -> readTree("""
                        {"tools":[{"name":"demo_read","description":"demo tool",
                          "inputSchema":{"type":"object","properties":{}},
                          "annotations":{"readOnlyHint":true}}]}""");
                case "tools/call" -> failNextCall
                        ? readTree("{\"content\":[{\"type\":\"text\",\"text\":\"boom\"}],\"isError\":true}")
                        : readTree("{\"content\":[{\"type\":\"text\",\"text\":\"called\"}],\"isError\":false}");
                default -> null;
            };
            if (result == null) {
                writeJsonRpc(exchange, request, null, -32601, "Method not found");
                return;
            }
            writeJsonRpc(exchange, request, result, 0, null);
        }

        private JsonNode readTree(String json) {
            try {
                return mapper.readTree(json);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private void writeJsonRpc(HttpExchange exchange, JsonNode request, JsonNode result,
                int errorCode, String errorMessage) throws IOException {
            ObjectNode response = mapper.createObjectNode();
            response.put("jsonrpc", "2.0");
            response.set("id", request.path("id"));
            if (result != null) {
                response.set("result", result);
            } else {
                ObjectNode error = response.putObject("error");
                error.put("code", errorCode);
                error.put("message", errorMessage);
            }
            byte[] bytes = mapper.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        private record Recorded(String method, TreeMap<String, List<String>> headers, String body) {

            String header(String name) {
                List<String> values = headers.get(name);
                return values == null || values.isEmpty() ? null : values.get(0);
            }
        }
    }
}
