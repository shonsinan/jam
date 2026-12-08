package io.jam.protocol.transport;

import java.util.List;
import java.util.Map;

/**
 * Transport response.
 */
public record Response(int status, Map<String, List<String>> headers, String body) {

    public boolean isSuccess() {
        return status >= 200 && status < 300;
    }
}
