package io.jam.memory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One memory entry attached to a session.
 */
public record MemoryRecord(
        String id,
        String sessionId,
        String role,
        String content,
        long timestamp,
        Map<String, Object> metadata) {

    public MemoryRecord {
        metadata = metadata == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public static MemoryRecord of(String id, String sessionId, String role, String content) {
        return new MemoryRecord(id, sessionId, role, content, System.currentTimeMillis(), Collections.emptyMap());
    }
}
