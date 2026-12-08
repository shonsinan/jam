package io.jam.logic.score;

import io.jam.logic.intent.Intent;

/**
 * Input for answer scoring.
 */
public record ScoreRequest(
        String input,
        Intent intent,
        String answer,
        boolean toolUsed,
        boolean error,
        int step) {
}
