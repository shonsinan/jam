package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import io.jam.common.url.JamURL;
import io.jam.protocol.transport.Client;
import io.jam.protocol.transport.HttpTransport;
import io.jam.protocol.transport.Request;
import io.jam.protocol.transport.Response;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MCP client over Streamable HTTP. jam is host-side only: it consumes remote MCP servers and
 * exposes nothing itself.
 *
 * <p>Every request is self-describing: identity travels in {@code params._meta}
 * (protocolVersion + clientInfo + clientCapabilities) and routing hints travel in the
 * {@code MCP-Protocol-Version} / {@code Mcp-Method} / {@code Mcp-Name} headers, so gateways can
 * route without parsing the body.
 *
 * <p>Connection prefers the stateless {@code server/discover} probe and falls back to the legacy
 * {@code initialize} handshake when the server does not know that method.
 */
public class McpClient {

    /** Protocol revisions this client can speak, newest first. */
    public static final List<String> SUPPORTED_VERSIONS = List.of("2026-07-28", "2025-11-25");

    /** Freshness hint applied to a tools/list result that omits {@code ttlMs}. */
    public static final long DEFAULT_TTL_MS = 60_000L;

    /** Placeholder substituted for the held credential wherever content leaves the client. */
    public static final String REDACTED = "[REDACTED]";

    private static final Logger LOG = LoggerFactory.getLogger(McpClient.class);

    private final String endpoint;
    private final String apiKey;
    private final String clientName;
    private final String clientVersion;
    private final HttpTransport transport = new HttpTransport();
    private final JsonRpc jsonRpc = new JsonRpc();
    private final AtomicInteger ids = new AtomicInteger();
    private final AtomicLong scrubHits = new AtomicLong();
    private volatile String protocolVersion;
    private volatile JsonNode serverInfo;

    public McpClient(String endpoint, String apiKey) {
        this(endpoint, apiKey, "");
    }

    public McpClient(String endpoint, String apiKey, String protocolVersion) {
        this.endpoint = endpoint;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.protocolVersion = protocolVersion == null || protocolVersion.isBlank()
                ? configuredVersion() : protocolVersion;
        this.clientName = System.getProperty("jam.mcp.client-name", "jam");
        this.clientVersion = System.getProperty("jam.mcp.client-version", "0.1.0");
    }

    private static String configuredVersion() {
        String configured = System.getProperty("jam.mcp.protocol-version");
        if (configured == null || configured.isEmpty()) {
            configured = System.getenv("JAM_MCP_PROTOCOL_VERSION");
        }
        return configured == null || configured.isEmpty() ? SUPPORTED_VERSIONS.get(0) : configured;
    }

    /**
     * Connects to the server. Prefers the stateless discovery dialect; falls back to the legacy
     * initialize handshake when the server answers "method not found" for {@code server/discover}.
     */
    public void connect() {
        try {
            JsonNode discovered = discover();
            negotiate(discovered.path("protocolVersions"));
            serverInfo = discovered.path("serverInfo");
        } catch (McpException e) {
            if (e.code() != McpException.METHOD_NOT_FOUND) {
                throw e;
            }
            initialize();
        }
    }

    /** Stateless capability probe (2026-07-28 dialect): no session is created. */
    public JsonNode discover() {
        return call("server/discover", Map.of(), null);
    }

    /** Legacy handshake for servers that predate server/discover; negotiates the version. */
    public JsonNode initialize() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", protocolVersion);
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", clientName, "version", clientVersion));
        // Legacy dialect: identity travels as top-level params, no _meta injection.
        JsonNode result = call("initialize", params, null, false);
        String negotiated = result.path("protocolVersion").asText("");
        if (!negotiated.isEmpty()) {
            protocolVersion = negotiated;
        }
        serverInfo = result.path("serverInfo");
        return result;
    }

    private void negotiate(JsonNode versions) {
        for (String supported : SUPPORTED_VERSIONS) {
            for (JsonNode offered : versions) {
                if (supported.equals(offered.asText())) {
                    protocolVersion = supported;
                    return;
                }
            }
        }
    }

    /** The protocol revision negotiated during {@link #connect()}. */
    public String protocolVersion() {
        return protocolVersion;
    }

    /** Server info returned by discover or initialize; empty node before connect. */
    public JsonNode serverInfo() {
        return serverInfo == null ? com.fasterxml.jackson.databind.node.NullNode.getInstance() : serverInfo;
    }

    /** tools/list result together with the server-declared freshness hints. */
    public record ToolListing(List<ToolDescriptor> tools, long ttlMs, String cacheScope) {
    }

    public ToolListing listTools() {
        JsonNode result = call("tools/list", Map.of(), null);
        List<ToolDescriptor> tools = new ArrayList<>();
        for (JsonNode tool : result.path("tools")) {
            JsonNode annotations = tool.path("annotations");
            boolean readOnly = annotations.path("readOnlyHint").asBoolean(false);
            boolean destructive = annotations.path("destructiveHint").asBoolean(false);
            ToolPermission permission = readOnly ? ToolPermission.READ
                    : destructive ? ToolPermission.IRREVERSIBLE : ToolPermission.WRITE;
            tools.add(ToolDescriptor.of(
                    scrub(tool.path("name").asText()),
                    scrub(tool.path("description").asText("")),
                    scrub(tool.path("inputSchema").toString()),
                    permission,
                    permission != ToolPermission.READ));
        }
        return new ToolListing(tools, result.path("ttlMs").asLong(DEFAULT_TTL_MS),
                result.path("cacheScope").asText("public"));
    }

    public ToolResult callTool(String name, Map<String, Object> arguments) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", name);
        params.put("arguments", arguments);
        JsonNode result = call("tools/call", params, name);
        StringBuilder content = new StringBuilder();
        for (JsonNode item : result.path("content")) {
            if (item.hasNonNull("text")) {
                content.append(item.get("text").asText());
            }
        }
        if (result.path("isError").asBoolean(false)) {
            return ToolResult.error(scrub(content.toString()));
        }
        return ToolResult.ok(scrub(content.toString()));
    }

    /** Total credential occurrences replaced at the egress boundary (operational record). */
    public long scrubHits() {
        return scrubHits.get();
    }

    /**
     * Egress sweep: the held credential must never appear in model-visible content. Every hit
     * is replaced with {@link #REDACTED} and counted; the raw value is never logged.
     */
    private String scrub(String text) {
        if (apiKey.isEmpty() || text == null || !text.contains(apiKey)) {
            return text;
        }
        int hits = 0;
        int from = 0;
        while ((from = text.indexOf(apiKey, from)) >= 0) {
            hits++;
            from += apiKey.length();
        }
        scrubHits.addAndGet(hits);
        LOG.warn("egress sweep replaced {} credential occurrence(s) for {}", hits, endpoint);
        return text.replace(apiKey, REDACTED);
    }

    private JsonNode call(String method, Map<String, Object> params, String targetName) {
        return call(method, params, targetName, true);
    }

    private JsonNode call(String method, Map<String, Object> params, String targetName,
            boolean withMeta) {
        Map<String, Object> effectiveParams = new LinkedHashMap<>(params == null ? Map.of() : params);
        if (withMeta) {
            effectiveParams.put("_meta", selfMeta());
        }
        String body = jsonRpc.request(ids.incrementAndGet(), method, effectiveParams);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json");
        headers.put("MCP-Protocol-Version", protocolVersion);
        headers.put("Mcp-Method", method);
        if (targetName != null && !targetName.isEmpty()) {
            headers.put("Mcp-Name", targetName);
        }
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        try (Client client = transport.connect(JamURL.valueOf(endpoint))) {
            Response response = client.execute(Request.post(endpoint, headers, body));
            if (!response.isSuccess()) {
                throw new McpException(-32603, "MCP request failed with status " + response.status());
            }
            JsonNode root = jsonRpc.parse(response.body());
            if (root.has("error")) {
                JsonNode error = root.get("error");
                // The server may echo the credential in an error message; sweep before it
                // can propagate into model-visible tool errors.
                throw new McpException(error.path("code").asInt(-32000),
                        scrub(error.path("message").asText(String.valueOf(error))));
            }
            return root.path("result");
        }
    }

    private Map<String, Object> selfMeta() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protocolVersion", protocolVersion);
        meta.put("io.modelcontextprotocol/clientInfo",
                Map.of("name", clientName, "version", clientVersion));
        meta.put("io.modelcontextprotocol/clientCapabilities", Map.of());
        return meta;
    }
}
