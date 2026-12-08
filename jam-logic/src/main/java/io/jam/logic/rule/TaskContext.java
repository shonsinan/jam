package io.jam.logic.rule;

import io.jam.logic.intent.Intent;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Input of the task rule engine.
 */
public record TaskContext(
        Intent intent,
        String input,
        int maxSteps,
        Set<String> availableTools,
        int step) {

    public TaskContext {
        intent = intent == null ? Intent.UNKNOWN : intent;
        availableTools = availableTools == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(availableTools));
    }
}
