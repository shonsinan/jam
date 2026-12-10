package io.jam.config;

/** One remote MCP server entry. jam is host-side only; these entries describe servers to consume. */
public class McpServerConfig {

    /** Server id; used as the qualified-name namespace when tool names collide across servers. */
    public String id = "default";
    /** Streamable HTTP endpoint, e.g. http://127.0.0.1:3000/mcp */
    public String endpoint = "";
    /** Bearer token held by the client; never exposed to the model. */
    public String apiKey = "";
    /** Optional protocol revision override; empty uses the client default (newest supported). */
    public String protocolVersion = "";
}
