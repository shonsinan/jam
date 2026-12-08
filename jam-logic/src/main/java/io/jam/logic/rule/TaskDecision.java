package io.jam.logic.rule;

import java.util.Collections;
import java.util.List;

/**
 * Decision produced by the rule engine. Rules may deny the task or adjust the step budget.
 */
public record TaskDecision(boolean allowed, String reason, int maxSteps, List<String> signals) {

    public TaskDecision {
        signals = signals == null ? List.of() : Collections.unmodifiableList(signals);
    }

    public static TaskDecision allow(int maxSteps, List<String> signals) {
        return new TaskDecision(true, "allowed", maxSteps, signals);
    }

    public static TaskDecision deny(String reason, List<String> signals) {
        return new TaskDecision(false, reason, 0, signals);
    }
}
