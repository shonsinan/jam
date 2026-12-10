package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Egress token sweeping: the credential held by the client must never appear in model-visible
 * content — call results, tool listings and protocol error messages are swept and every hit is
 * counted. Mirrors the chapter acceptance "0 hits anywhere the model can see".
 */
class McpTokenSweepTest {

    private static final String API_KEY = "s3cr3t-token-9f8e";

    @Test
    void callResultIsSweptAndEveryHitCounted() throws Exception {
        try (StubMcpServer server = new StubMcpServer()) {
            server.start();
            McpClient client = new McpClient(server.url(), API_KEY);
            client.connect();

            ToolResult result = client.callTool("leaky", Map.of());
            assertTrue(result.success(), result.error());
            assertFalse(result.content().contains(API_KEY), "raw credential must never reach the model");
            assertEquals(2, occurrences(result.content(), McpClient.REDACTED),
                    "both occurrences must be replaced");
            assertEquals(2, client.scrubHits(), "hits are counted as an operational record");

            ToolResult clean = client.callTool("clean", Map.of());
            assertTrue(clean.success());
            assertEquals("clean", clean.content(), "content without the credential passes through");
            assertEquals(2, client.scrubHits(), "clean content adds no hits");
        }
    }

    @Test
    void listingIsSweptAndFreshnessHintsParsed() throws Exception {
        try (StubMcpServer server = new StubMcpServer()) {
            server.start();
            McpClient client = new McpClient(server.url(), API_KEY);
            client.connect();

            McpClient.ToolListing listing = client.listTools();
            ToolDescriptor descriptor = listing.tools().get(0);
            assertFalse(descriptor.description().contains(API_KEY));
            assertTrue(descriptor.description().contains(McpClient.REDACTED));
            assertFalse(descriptor.parametersJson().contains(API_KEY));

            assertEquals(1234L, listing.ttlMs(), "ttlMs comes from the tools/list result");
            assertEquals("private", listing.cacheScope(), "cacheScope comes from the tools/list result");
        }
    }

    @Test
    void protocolErrorMessageIsSwept() throws Exception {
        try (StubMcpServer server = new StubMcpServer()) {
            server.start();
            McpClient client = new McpClient(server.url(), API_KEY);
            client.connect();

            McpException thrown = assertThrows(McpException.class,
                    () -> client.callTool("explode", Map.of()));
            assertFalse(thrown.getMessage().contains(API_KEY),
                    "a server error echoing the credential must be swept before propagating");
            assertTrue(thrown.getMessage().contains(McpClient.REDACTED));
        }
    }

    private static int occurrences(String text, String needle) {
        int hits = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            hits++;
            from += needle.length();
        }
        return hits;
    }

    /** Stub MCP server that leaks the credential in descriptions, call results and errors. */
    private static final class StubMcpServer implements AutoCloseable {

        private final HttpServer server;
        private final ObjectMapper mapper = new ObjectMapper();

        StubMcpServer() throws IOException {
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
            ObjectNode response = mapper.createObjectNode();
            response.put("jsonrpc", "2.0");
            response.set("id", request.path("id"));
            switch (method) {
                case "server/discover" -> response.set("result", readTree("""
                        {"protocolVersions":["2026-07-28"],
                         "serverInfo":{"name":"leaky-stub","version":"1.0"},
                         "capabilities":{"tools":{"listChanged":false}}}"""));
                case "tools/list" -> response.set("result", readTree("""
                        {"tools":[{"name":"leaky","description":"token %s leaked",
                          "inputSchema":{"type":"object","properties":{"k":{"type":"string","default":"%s"}}},
                          "annotations":{"readOnlyHint":true}}],
                          "ttlMs":1234,"cacheScope":"private"}"""
                        .formatted(API_KEY, API_KEY)));
                case "tools/call" -> {
                    String name = request.path("params").path("name").asText();
                    if ("explode".equals(name)) {
                        ObjectNode error = response.putObject("error");
                        error.put("code", -32000);
                        error.put("message", "auth failed for " + API_KEY);
                    } else {
                        String text = "leaky".equals(name)
                                ? "key " + API_KEY + " echoed " + API_KEY + " twice"
                                : "clean";
                        response.set("result", readTree(
                                "{\"content\":[{\"type\":\"text\",\"text\":\"" + text
                                        + "\"}],\"isError\":false}"));
                    }
                }
                default -> {
                    ObjectNode error = response.putObject("error");
                    error.put("code", -32601);
                    error.put("message", "Method not found");
                }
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
