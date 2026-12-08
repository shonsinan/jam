package io.jam.memory;

/**
 * Deterministic decision table from chapter 12. Rules are checked in order R1..R4:
 * archive large raw material, record timed events, keep replaceable cross-session facts, and let
 * everything else stay in the session layer. When no rule matches the candidate is rejected with
 * the missing criterion instead of being defaulted into a layer.
 */
public class RuleMemoryClassifier {

    private static final int RAW_ARCHIVE_CHARS = 800;

    public MemoryDecision classify(MemoryCandidate candidate) {
        if (candidate == null || candidate.content().isBlank()) {
            return MemoryDecision.reject("R0", "missing content");
        }
        if (candidate.raw() && candidate.content().length() > RAW_ARCHIVE_CHARS) {
            return MemoryDecision.accept(MemoryLayer.ARCHIVE, false, "R1",
                    "large raw material is archived and fetched on demand");
        }
        if (candidate.occurredAt() > 0 || !candidate.sourceTurns().isEmpty()) {
            return MemoryDecision.accept(MemoryLayer.EPISODIC, candidate.alwaysNeeded(), "R2",
                    "event with time and/or source turns");
        }
        if (candidate.crossSession() && !candidate.subject().isBlank()
                && !candidate.attribute().isBlank() && !candidate.value().isBlank()) {
            return MemoryDecision.accept(MemoryLayer.SEMANTIC, candidate.alwaysNeeded(), "R3",
                    "replaceable cross-session fact");
        }
        if (!candidate.alwaysNeeded()) {
            return MemoryDecision.accept(MemoryLayer.SESSION, false, "R4",
                    "only useful for the current session");
        }
        return MemoryDecision.reject("R0",
                "cannot decide destination: missing timestamp, source turns or subject/attribute/value");
    }
}
