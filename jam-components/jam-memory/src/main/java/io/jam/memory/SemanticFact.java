package io.jam.memory;

import java.util.UUID;

/**
 * A semantic fact: one active value per scope + subject + attribute. Superseded facts stay in the
 * store as an auditable chain instead of being deleted.
 */
public record SemanticFact(
        String id,
        String scope,
        FactKind kind,
        String subject,
        String attribute,
        String value,
        int importance,
        double confidence,
        int trust,
        String source,
        long createdAt,
        long expiresAt,
        String supersededBy,
        FactStatus status,
        boolean alwaysNeeded) {

    private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

    public SemanticFact {
        if (id == null || id.isBlank()) {
            id = "fact-" + UUID.randomUUID();
        }
        scope = scope == null || scope.isBlank() ? "default" : scope.trim();
        kind = kind == null ? FactKind.PREFERENCE : kind;
        subject = subject == null ? "" : subject.trim();
        attribute = attribute == null ? "" : attribute.trim();
        value = value == null ? "" : value.trim();
        importance = importance <= 0 ? kind.importance() : Math.min(3, importance);
        confidence = confidence <= 0 ? 0.8 : Math.min(1.0, confidence);
        trust = trust <= 0 ? 1 : Math.min(3, trust);
        source = source == null ? "" : source;
        createdAt = createdAt <= 0 ? System.currentTimeMillis() : createdAt;
        expiresAt = expiresAt <= 0 ? createdAt + kind.ttlDays() * DAY_MILLIS : expiresAt;
        supersededBy = supersededBy == null ? "" : supersededBy;
        status = status == null ? FactStatus.ACTIVE : status;
    }

    public static SemanticFact of(String scope, FactKind kind, String subject, String attribute,
            String value, boolean alwaysNeeded) {
        return new SemanticFact("", scope, kind, subject, attribute, value, 0, 0, 0, "conversation",
                System.currentTimeMillis(), 0, "", FactStatus.ACTIVE, alwaysNeeded);
    }

    public boolean active() {
        return status == FactStatus.ACTIVE;
    }

    public String key() {
        return (scope + "|" + kind + "|" + subject + "|" + attribute).toLowerCase();
    }

    public SemanticFact supersededBy(String replacementId) {
        return new SemanticFact(id, scope, kind, subject, attribute, value, importance, confidence,
                trust, source, createdAt, expiresAt, replacementId, FactStatus.SUPERSEDED, alwaysNeeded);
    }

    public SemanticFact expire() {
        return new SemanticFact(id, scope, kind, subject, attribute, value, importance, confidence,
                trust, source, createdAt, expiresAt, supersededBy, FactStatus.EXPIRED, alwaysNeeded);
    }

    public SemanticFact reactivate() {
        return new SemanticFact(id, scope, kind, subject, attribute, value, importance, confidence,
                trust, source, createdAt, expiresAt, "", FactStatus.ACTIVE, alwaysNeeded);
    }
}
