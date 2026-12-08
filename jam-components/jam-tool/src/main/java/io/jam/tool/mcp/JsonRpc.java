package io.jam.tool.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.protocol.RpcException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal JSON-RPC 2.0 message helper used by the MCP client.
 */
public class JsonRpc {

    private final ObjectMapper mapper = new ObjectMapper();

    public String request(int id, String method, Map<String, Object> params) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", id);
        request.put("method", method);
        request.put("params", params == null ? Map.of() : params);
        try {
            return mapper.writeValueAsString(request);
        } catch (Exception e) {
            throw new RpcException("Failed to encode JSON-RPC request", e);
        }
    }

    public JsonNode parse(String body) {
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            throw new RpcException("Failed to parse JSON-RPC response", e);
        }
    }
}
