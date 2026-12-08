package io.jam.logic.score;

import io.jam.common.extension.SPI;

/**
 * Scores candidate answers so the loop can decide whether to refine them.
 */
@SPI("default")
public interface AnswerScorer {

    ScoreResult score(ScoreRequest request);
}
