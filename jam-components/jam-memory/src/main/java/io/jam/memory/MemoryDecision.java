package io.jam.memory;

import java.util.List;

/**
 * Classification result: destination, resident flag, matched rules and the reason.
 */
public record MemoryDecision(
        boolean accepted,
        MemoryLayer destination,
        boolean resident,
        List<String> matchedRules,
        String reason) {

    public MemoryDecision {
        matchedRules = matchedRules == null ? List.of() : List.copyOf(matchedRules);
    }

    public static MemoryDecision accept(MemoryLayer layer, boolean resident, String rule, String reason) {
        return new MemoryDecision(true, layer, resident, List.of(rule), reason);
    }

    public static MemoryDecision reject(String rule, String reason) {
        return new MemoryDecision(false, null, false, List.of(rule), reason);
    }
}
