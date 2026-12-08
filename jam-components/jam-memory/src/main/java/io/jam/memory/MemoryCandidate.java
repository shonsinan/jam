package io.jam.memory;

import java.util.List;

/**
 * Candidate information to classify into a memory layer.
 */
public record MemoryCandidate(
        String content,
        String scope,
        FactKind kind,
        String subject,
        String attribute,
        String value,
        long occurredAt,
        List<String> sourceTurns,
        boolean alwaysNeeded,
        boolean raw,
        boolean crossSession,
        double confidence) {

    public MemoryCandidate {
        content = content == null ? "" : content;
        scope = scope == null || scope.isBlank() ? "default" : scope;
        kind = kind == null ? FactKind.PREFERENCE : kind;
        subject = subject == null ? "" : subject;
        attribute = attribute == null ? "" : attribute;
        value = value == null ? "" : value;
        sourceTurns = sourceTurns == null ? List.of() : List.copyOf(sourceTurns);
        confidence = confidence <= 0 ? 0.8 : Math.min(1.0, confidence);
    }
}
