package io.jam.memory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * An episodic memory: what happened, when, in which scope, and which turns produced it.
 */
public record Episode(
        String id,
        String scope,
        String kind,
        String summary,
        String subject,
        long occurredAt,
        List<String> sourceTurns) {

    public Episode {
        scope = scope == null || scope.isBlank() ? "default" : scope.trim();
        kind = kind == null || kind.isBlank() ? "event" : kind;
        summary = summary == null ? "" : summary.trim();
        subject = subject == null ? "" : subject.trim();
        occurredAt = occurredAt <= 0 ? System.currentTimeMillis() : occurredAt;
        sourceTurns = sourceTurns == null ? List.of() : List.copyOf(sourceTurns);
        if (id == null || id.isBlank()) {
            id = "ep-" + hash(scope + "|" + occurredAt + "|" + summary);
        }
    }

    public static Episode of(String scope, String summary, long occurredAt, List<String> sourceTurns) {
        return new Episode("", scope, "event", summary, "", occurredAt, sourceTurns);
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
