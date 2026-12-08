package io.jam.orchestrator.execute;

import io.jam.common.extension.SPI;
import io.jam.orchestrator.plan.PlanStep;

/**
 * Executes plan steps: tool calls, model calls or custom actions.
 */
@SPI("default")
public interface ActionExecutor {

    ActionResult execute(PlanStep step, ExecutionContext context);
}
