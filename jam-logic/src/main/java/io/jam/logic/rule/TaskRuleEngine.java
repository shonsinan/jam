package io.jam.logic.rule;

import io.jam.common.extension.SPI;

/**
 * Applies task rules before the agent loop starts.
 */
@SPI("default")
public interface TaskRuleEngine {

    TaskDecision evaluate(TaskContext context);
}
