package io.jam.tool.mcp;

import io.jam.tool.NamespacedToolProvider;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Exposes tools of one remote MCP server as local tools. The server id acts as the qualified-name
 * namespace when the same tool name exists on another server. An unreachable server degrades to
 * an empty (or stale) catalog instead of breaking the whole registry.
 *
 * <p>The tool catalog is cached under the server-declared freshness hints ({@code ttlMs} and
 * {@code cacheScope} from tools/list): reads inside the freshness window never touch the server,
 * the first read past expiry lazily refetches, and a failed refresh falls back to the stale
 * listing. A {@code private} scope is honored conservatively — jam has a single catalog consumer,
 * so a private listing is simply never reused past its fetch and every read goes back upstream.
 */
public class McpToolProvider implements NamespacedToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(McpToolProvider.class);

    /** Minimum delay between two upstream fetch attempts, so a down server is not hammered. */
    private static final long REFRESH_RETRY_BACKOFF_MS = 1_000L;

    private final String serverId;
    private final String endpoint;
    private final String apiKey;
    private final String protocolVersion;
    private volatile Catalog catalog;
    private volatile long lastFailureMs;

    /** Legacy single-server entry: endpoint/api-key from system properties or environment. */
    public McpToolProvider() {
        String configured = System.getProperty("jam.mcp.endpoint");
        if (configured == null || configured.isEmpty()) {
            configured = System.getenv("JAM_MCP_ENDPOINT");
        }
        String key = System.getProperty("jam.mcp.api-key");
        if (key == null || key.isEmpty()) {
            key = System.getenv("JAM_MCP_API_KEY");
        }
        this.serverId = "default";
        this.endpoint = configured == null ? "" : configured;
        this.apiKey = key == null ? "" : key;
        this.protocolVersion = "";
    }

    public McpToolProvider(String serverId, String endpoint, String apiKey) {
        this(serverId, endpoint, apiKey, "");
    }

    public McpToolProvider(String serverId, String endpoint, String apiKey, String protocolVersion) {
        this.serverId = serverId == null || serverId.isBlank() ? "default" : serverId.trim();
        this.endpoint = endpoint == null ? "" : endpoint;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.protocolVersion = protocolVersion == null ? "" : protocolVersion;
    }

    @Override
    public String name() {
        return "mcp." + serverId;
    }

    @Override
    public String namespace() {
        return serverId;
    }

    public String endpoint() {
        return endpoint;
    }

    @Override
    public List<Tool> tools() {
        if (endpoint.isEmpty()) {
            return List.of();
        }
        Catalog current = catalog;
        if (current != null && current.fresh(System.currentTimeMillis())) {
            return current.tools();
        }
        synchronized (this) {
            long now = System.currentTimeMillis();
            current = catalog;
            if (current != null && current.fresh(now)) {
                return current.tools();
            }
            // Throttle retries after a failure so a catalog read does not block on a network
            // timeout every time while the server is down.
            if (now - lastFailureMs < REFRESH_RETRY_BACKOFF_MS) {
                return current == null ? List.of() : current.tools();
            }
            try {
                Catalog fetched = fetch();
                catalog = fetched;
                LOG.info("mcp server '{}' catalog refreshed: {} tool(s) from {}",
                        serverId, fetched.tools().size(), endpoint);
                return fetched.tools();
            } catch (RuntimeException e) {
                lastFailureMs = System.currentTimeMillis();
                if (current != null) {
                    LOG.warn("mcp server '{}' catalog refresh failed, serving the stale listing: {}",
                            serverId, e.getMessage());
                    return current.tools();
                }
                LOG.warn("mcp server '{}' unavailable, contributing no tools: {}",
                        serverId, e.getMessage());
                return List.of();
            }
        }
    }

    /**
     * True once the cached listing passed its server-declared TTL. A recent failure holds off the
     * report briefly so a down server does not force a re-index on every catalog read.
     */
    @Override
    public boolean catalogStale() {
        Catalog current = catalog;
        long now = System.currentTimeMillis();
        return current != null && !current.fresh(now)
                && now - lastFailureMs >= REFRESH_RETRY_BACKOFF_MS;
    }

    private Catalog fetch() {
        McpClient client = new McpClient(endpoint, apiKey, protocolVersion);
        client.connect();
        McpClient.ToolListing listing = client.listTools();
        List<Tool> loaded = new ArrayList<>();
        for (ToolDescriptor descriptor : listing.tools()) {
            loaded.add(new McpTool(client, descriptor));
        }
        boolean shared = !"private".equalsIgnoreCase(listing.cacheScope());
        return new Catalog(List.copyOf(loaded), System.currentTimeMillis(), listing.ttlMs(), shared);
    }

    /** Cached listing; a private scope is kept only as the stale fallback, never served fresh. */
    private record Catalog(List<Tool> tools, long fetchedAtMs, long ttlMs, boolean shared) {

        boolean fresh(long nowMs) {
            return shared && nowMs - fetchedAtMs <= ttlMs;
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
            // The remote server always sees the bare name; the qualified name is host-side only.
            return client.callTool(call.name(), call.arguments());
        }
    }
}
