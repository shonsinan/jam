package io.jam.logic.loop;

import io.jam.logic.intent.Intent;

/**
 * Snapshot used to decide whether the agent loop should continue.
 */
public record LoopState(
        int step,
        int maxSteps,
        Intent intent,
        boolean hasToolCalls,
        double score,
        double threshold,
        boolean error) {
}
