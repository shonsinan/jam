package io.jam.orchestrator.plan;

import io.jam.common.extension.SPI;

/**
 * Planning extension point. The default planner delegates actual tool selection to the tool calling
 * model while still producing an explicit plan for observability.
 */
@SPI("simple")
public interface Planner {

    Plan plan(PlanningContext context);
}
