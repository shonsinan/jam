package io.jam.tool.mcp;

/** JSON-RPC error returned by an MCP server, carrying the standard error code. */
public class McpException extends RuntimeException {

    public static final int METHOD_NOT_FOUND = -32601;

    private final int code;

    public McpException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int code() {
        return code;
    }
}
