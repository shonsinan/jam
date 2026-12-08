package io.jam.logic.score;

import java.util.Collections;
import java.util.List;

/**
 * Score in the range 0..1 with an explanation, used by the loop controller.
 */
public record ScoreResult(double score, String reason, List<String> signals) {

    public ScoreResult {
        signals = signals == null ? List.of() : Collections.unmodifiableList(signals);
    }
}
