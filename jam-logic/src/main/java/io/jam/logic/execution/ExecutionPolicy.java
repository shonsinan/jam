package io.jam.logic.execution;

import io.jam.common.extension.SPI;
import io.jam.logic.intent.Intent;

/**
 * Resolves the execution budget for a turn.
 */
@SPI("default")
public interface ExecutionPolicy {

    ExecutionBudget resolve(Intent intent, String input, int agentMaxSteps);
}
