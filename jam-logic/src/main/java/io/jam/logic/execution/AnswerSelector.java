package io.jam.logic.execution;

import io.jam.common.extension.SPI;

import java.util.List;

/**
 * Selects the final answer from multiple samples.
 */
@SPI("vote")
public interface AnswerSelector {

    String select(List<String> candidates);
}
