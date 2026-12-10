package io.jam.ui.html;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jam.ui.UiContext;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Minimal JSON HTTP server exposing the runtime state, chat, capability actions and audit records to
 * the HTML UI.
 */
final class UiHttpServer {

    private static final String INDEX_RESOURCE = "ui/index.html";

    private final UiContext context;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpServer server;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);

    UiHttpServer(UiContext context, String host, int port) throws IOException {
        this.context = context;
        this.server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/", this::handleIndex);
        server.createContext("/api/state", this::handleState);
        server.createContext("/api/chat", this::handleChat);
        server.createContext("/api/action", this::handleAction);
        server.createContext("/api/knowledge/import", this::handleKnowledgeImport);
        server.createContext("/api/audit", this::handleAudit);
        server.createContext("/api/health", exchange -> writeJson(exchange, 200, Map.of("status", "UP")));
    }

    void start() {
        server.setExecutor(executor);
        server.start();
    }

    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    int port() {
        return server.getAddress().getPort();
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            writeJson(exchange, 404, Map.of("error", "not found"));
            return;
        }
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(INDEX_RESOURCE)) {
            if (input == null) {
                write(exchange, 404, "text/plain; charset=utf-8", "index.html not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            write(exchange, 200, "text/html; charset=utf-8", input.readAllBytes());
        }
    }

    private void handleState(HttpExchange exchange) throws IOException {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("application", context.applicationName());
        state.put("components", context.components());
        state.put("capabilities", context.capabilities());
        state.put("features", context.features());
        state.put("knowledgeChunks", context.knowledgeChunkCount());
        state.put("knowledgeExtensions", context.knowledgeSupportedExtensions());
        writeJson(exchange, 200, state);
    }

    private void handleKnowledgeImport(HttpExchange exchange) throws IOException {
        try {
            Map<String, Object> body = readJson(exchange);
            String path = String.valueOf(body.getOrDefault("path", ""));
            String result = context.importKnowledgeDocument(path);
            writeJson(exchange, 200, Map.of(
                    "result", result,
                    "chunks", context.knowledgeChunkCount()));
        } catch (RuntimeException e) {
            writeJson(exchange, 500, Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @SuppressWarnings("unchecked")
    private void handleChat(HttpExchange exchange) throws IOException {
        try {
            Map<String, Object> body = readJson(exchange);
            String sessionId = String.valueOf(body.getOrDefault("sessionId", "default"));
            String input = String.valueOf(body.getOrDefault("input", ""));
            String userId = String.valueOf(body.getOrDefault("userId", ""));
            List<String> features = body.get("features") instanceof List<?> list
                    ? list.stream().map(String::valueOf).toList()
                    : List.of();
            writeJson(exchange, 200, context.chat(sessionId, input, features, userId));
        } catch (RuntimeException e) {
            writeJson(exchange, 500, Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @SuppressWarnings("unchecked")
    private void handleAction(HttpExchange exchange) throws IOException {
        try {
            Map<String, Object> body = readJson(exchange);
            String capabilityId = String.valueOf(body.getOrDefault("capabilityId", ""));
            String action = String.valueOf(body.getOrDefault("action", ""));
            Map<String, Object> arguments = body.get("arguments") instanceof Map
                    ? (Map<String, Object>) body.get("arguments")
                    : Map.of();
            Object result = context.invokeAction(capabilityId, action, arguments);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("result", result);
            writeJson(exchange, 200, payload);
        } catch (RuntimeException e) {
            writeJson(exchange, 500, Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    private void handleAudit(HttpExchange exchange) throws IOException {
        int limit = 20;
        String query = exchange.getRequestURI().getQuery();
        if (query != null && query.startsWith("limit=")) {
            try {
                limit = Integer.parseInt(query.substring("limit=".length()));
            } catch (NumberFormatException ignored) {
                limit = 20;
            }
        }
        writeJson(exchange, 200, context.recentAudit(limit));
    }

    private Map<String, Object> readJson(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        if (bytes.length == 0) {
            return Map.of();
        }
        return mapper.readValue(bytes, new TypeReference<Map<String, Object>>() {
        });
    }

    private void writeJson(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(payload);
        write(exchange, status, "application/json; charset=utf-8", bytes);
    }

    private void write(HttpExchange exchange, int status, String contentType, byte[] bytes)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
