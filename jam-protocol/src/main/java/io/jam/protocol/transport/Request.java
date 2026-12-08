package io.jam.protocol.transport;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Outbound transport request.
 */
public record Request(String method, String url, Map<String, String> headers, String body) {

    public Request {
        method = method == null ? "GET" : method.toUpperCase();
        headers = headers == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
    }

    public static Request post(String url, Map<String, String> headers, String body) {
        return new Request("POST", url, headers, body);
    }

    public static Request get(String url, Map<String, String> headers) {
        return new Request("GET", url, headers, null);
    }
}
