package io.jam.logic.execution;

import java.util.List;

/**
 * Selects the final answer from multiple samples.
 */
public interface AnswerSelector {

    String select(List<String> candidates);
}
