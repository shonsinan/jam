package io.jam.memory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleMemoryClassifierTest {

    private final RuleMemoryClassifier classifier = new RuleMemoryClassifier();

    @Test
    void rejectsBlankContent() {
        MemoryDecision decision = classifier.classify(candidate("", false, false, 0, List.of()));

        assertFalse(decision.accepted());
        assertEquals("R0", decision.matchedRules().get(0));
    }

    @Test
    void archivesLargeRawMaterial() {
        String large = "x".repeat(900);
        MemoryDecision decision = classifier.classify(candidate(large, true, false, 0, List.of()));

        assertTrue(decision.accepted());
        assertEquals(MemoryLayer.ARCHIVE, decision.destination());
        assertEquals("R1", decision.matchedRules().get(0));
    }

    @Test
    void timedEventGoesToEpisodic() {
        MemoryDecision decision = classifier.classify(
                candidate("shipped release", false, false, System.currentTimeMillis(), List.of()));

        assertTrue(decision.accepted());
        assertEquals(MemoryLayer.EPISODIC, decision.destination());
        assertEquals("R2", decision.matchedRules().get(0));
    }

    @Test
    void crossSessionFactGoesToSemantic() {
        MemoryDecision decision = classifier.classify(candidate("user prefers dark", false, true, 0, List.of()));

        assertTrue(decision.accepted());
        assertEquals(MemoryLayer.SEMANTIC, decision.destination());
        assertEquals("R3", decision.matchedRules().get(0));
    }

    @Test
    void transientContentStaysInSession() {
        MemoryDecision decision = classifier.classify(candidate("just chatting", false, false, 0, List.of()));

        assertTrue(decision.accepted());
        assertEquals(MemoryLayer.SESSION, decision.destination());
        assertEquals("R4", decision.matchedRules().get(0));
    }

    @Test
    void rejectsWhenNoRuleMatches() {
        MemoryCandidate candidate = new MemoryCandidate("solid content", "default", FactKind.PREFERENCE,
                "", "", "", 0, List.of(), true, false, false, 0.8);

        MemoryDecision decision = classifier.classify(candidate);

        assertFalse(decision.accepted());
        assertNull(decision.destination());
    }

    private MemoryCandidate candidate(String content, boolean raw, boolean crossSession, long occurredAt,
            List<String> turns) {
        return new MemoryCandidate(content, "default", FactKind.PREFERENCE, "user", "attr", "value",
                occurredAt, turns, false, raw, crossSession, 0.8);
    }
}
