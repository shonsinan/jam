package io.jam.logic.rule;

import java.util.List;

/**
 * Verdict returned by a single task rule.
 */
public record RuleVerdict(boolean allowed, String reason, int maxSteps, List<String> signals) {

    public RuleVerdict {
        signals = signals == null ? List.of() : List.copyOf(signals);
    }

    public static RuleVerdict allow(int maxSteps, String signal) {
        return new RuleVerdict(true, "ok", maxSteps, List.of(signal));
    }

    public static RuleVerdict deny(String reason) {
        return new RuleVerdict(false, reason, 0, List.of(reason));
    }
}
