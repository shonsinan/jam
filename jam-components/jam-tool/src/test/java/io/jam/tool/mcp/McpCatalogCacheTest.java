package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.tool.DefaultToolInvoker;
import io.jam.tool.Tool;
import io.jam.tool.ToolDescriptor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TTL catalog caching against a stub MCP server: fresh reads stay local, the first read past the
 * server-declared TTL lazily refetches, a failed refresh serves the stale listing, and a private
 * cache scope is never reused across reads.
 */
class McpCatalogCacheTest {

    @Test
    void freshReadsDoNotHitUpstreamAndExpiredReadsRefetch() throws Exception {
        try (StubMcpServer server = new StubMcpServer(toolJson("alpha"), 250L, "public")) {
            server.start();
            McpToolProvider provider = new McpToolProvider("asset", server.url(), "");

            assertEquals(List.of("alpha"), names(provider.tools()));
            assertEquals(1, server.listCount.get());

            provider.tools();
            assertEquals(1, server.listCount.get(), "a fresh catalog must not touch the server");

            Thread.sleep(400);
            provider.tools();
            assertEquals(2, server.listCount.get(), "the first read past the TTL lazily refetches");
        }
    }

    @Test
    void failedRefreshFallsBackToTheStaleListing() throws Exception {
        try (StubMcpServer server = new StubMcpServer(toolJson("alpha"), 200L, "public")) {
            server.start();
            McpToolProvider provider = new McpToolProvider("asset", server.url(), "");
            assertEquals(List.of("alpha"), names(provider.tools()));

            server.failList = true;
            Thread.sleep(300);
            assertEquals(List.of("alpha"), names(provider.tools()),
                    "a failed refresh must serve the stale listing");
            assertEquals(2, server.listCount.get());

            provider.tools();
            assertEquals(2, server.listCount.get(),
                    "a recent failure throttles immediate retries against the down server");

            server.failList = false;
            Thread.sleep(1100);
            provider.tools();
            assertEquals(3, server.listCount.get(), "the next read recovers once the server is back");
        }
    }

    @Test
    void privateScopeIsNeverReusedAcrossReads() throws Exception {
        try (StubMcpServer server = new StubMcpServer(toolJson("alpha"), 60_000L, "private")) {
            server.start();
            McpToolProvider provider = new McpToolProvider("meter", server.url(), "");

            provider.tools();
            provider.tools();
            assertEquals(2, server.listCount.get(),
                    "a private listing must not be served from the shared cache");
        }
    }

    @Test
    void missingTtlFallsBackToTheClientDefault() throws Exception {
        try (StubMcpServer server = new StubMcpServer(toolJson("alpha"), null, "public")) {
            server.start();
            McpToolProvider provider = new McpToolProvider("asset", server.url(), "");

            provider.tools();
            provider.tools();
            assertEquals(1, server.listCount.get(),
                    "a listing without ttlMs is cached under the client default TTL");
        }
    }

    @Test
    void invokerReindexesWhenTheServerCatalogExpires() throws Exception {
        try (StubMcpServer server = new StubMcpServer(toolJson("alpha"), 200L, "public")) {
            server.start();
            DefaultToolInvoker invoker = new DefaultToolInvoker();
            invoker.setToolProviders(List.of(new McpToolProvider("asset", server.url(), "")));

            assertEquals(List.of("alpha"),
                    invoker.describe().stream().map(ToolDescriptor::name).toList());

            server.listing = server.readTree(toolJson("alpha", "beta"));
            Thread.sleep(300);
            List<String> exposed = invoker.describe().stream().map(ToolDescriptor::name).toList();
            assertTrue(exposed.contains("beta"),
                    "an expired catalog must be re-indexed with the refreshed listing");
            assertEquals(2, server.listCount.get());
        }
    }

    private static List<String> names(List<Tool> tools) {
        List<String> names = new ArrayList<>();
        for (Tool tool : tools) {
            names.add(tool.descriptor().name());
        }
        return names;
    }

    private static String toolJson(String... names) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < names.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"name\":\"").append(names[i])
                    .append("\",\"description\":\"d\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}},"
                            + "\"annotations\":{\"readOnlyHint\":true}}");
        }
        return json.append(']').toString();
    }

    /** Stub MCP server with a mutable listing, failure switch and tools/list call counter. */
    private static final class StubMcpServer implements AutoCloseable {

        private final HttpServer server;
        private final ObjectMapper mapper = new ObjectMapper();
        private final AtomicInteger listCount = new AtomicInteger();
        private final Long ttlMs;
        private final String cacheScope;
        private volatile JsonNode listing;
        private volatile boolean failList;

        StubMcpServer(String toolsJson, Long ttlMs, String cacheScope) throws IOException {
            this.listing = mapper.readTree(toolsJson);
            this.ttlMs = ttlMs;
            this.cacheScope = cacheScope;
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

        JsonNode readTree(String json) {
            try {
                return mapper.readTree(json);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private void handle(HttpExchange exchange) throws IOException {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonNode request = mapper.readTree(body);
            String method = request.path("method").asText();
            JsonNode result = switch (method) {
                case "server/discover" -> readTree("""
                        {"protocolVersions":["2026-07-28"],
                         "serverInfo":{"name":"stub","version":"1.0"},
                         "capabilities":{"tools":{"listChanged":false}}}""");
                case "tools/list" -> {
                    listCount.incrementAndGet();
                    if (failList) {
                        yield null;
                    }
                    ObjectNode payload = mapper.createObjectNode();
                    payload.set("tools", listing);
                    if (ttlMs != null) {
                        payload.put("ttlMs", ttlMs);
                    }
                    if (cacheScope != null) {
                        payload.put("cacheScope", cacheScope);
                    }
                    yield payload;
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
                error.put("code", failList ? -32603 : -32601);
                error.put("message", failList ? "listing exploded" : "Method not found");
            }
            byte[] bytes = mapper.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }
    }
}
